package com.ruoyi.gis.service;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisFeatureSaveResult;
import com.ruoyi.gis.domain.GisFeatureVo;
import com.ruoyi.gis.domain.GisLayer;
import com.ruoyi.gis.mapper.GisLayerMapper;
import org.geotools.geojson.geom.GeometryJSON;
import org.locationtech.jts.geom.Geometry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.StringReader;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 要素服务（API-501 ~ API-507）。
 *
 * <p>依据：详细设计 §6.9。核心设计是 <b>批量保存 + 版本乐观锁 + 部分成功</b>：
 * 逐条处理，冲突与失败逐条返回（5004 版本冲突 / 2009 要素不存在 / 2004 几何无效），
 * <b>不整批回滚</b>——批量标绘时用户不希望一个坏点导致整批白画。</p>
 *
 * <h3>为什么直接写 JDBC 而不是 MyBatis</h3>
 * 要素物理表是<b>动态建表</b>的（{@code lyr_*}），表名来自 {@code gis_layer} 元数据，
 * MyBatis 的静态 XML 无法表达。但表名与列名<b>全部经白名单校验</b>（见
 * {@link com.ruoyi.gis.service.LayerRegistrationService#assertIdentifier}），
 * 且值与几何一律走 {@link PreparedStatement} 占位符，不拼接。
 *
 * @author 项目实施组
 */
@Service
public class GisFeatureService {

    private static final Logger log = LoggerFactory.getLogger(GisFeatureService.class);

    /**
     * 数据源。用全限定名是为了避免与 RuoYi 的 {@code @DataSource} 注解同名冲突
     * （两者都叫 DataSource，单类型导入会歧义）。
     */
    private final javax.sql.DataSource dataSource;
    private final GisLayerMapper layerMapper;
    private final LayerRegistrationService registrationService;

    /** 几何质量校验器（§4.7） */
    private final com.ruoyi.gis.spatial.geom.GeometryValidator geometryValidator;

    public GisFeatureService(javax.sql.DataSource dataSource, GisLayerMapper layerMapper,
                             LayerRegistrationService registrationService,
                             com.ruoyi.gis.spatial.geom.GeometryValidator geometryValidator) {
        this.dataSource = dataSource;
        this.layerMapper = layerMapper;
        this.registrationService = registrationService;
        this.geometryValidator = geometryValidator;
    }

    /**
     * 批量保存要素（API-501）。
     *
     * @param layerId  图层 ID
     * @param features 要素列表（含 op）
     * @return 部分成功结果
     */
    @DataSource(DataSourceType.SLAVE)
    public GisFeatureSaveResult batchSave(Long layerId, List<GisFeatureVo> features) {
        GisLayer layer = layerMapper.selectLayerById(layerId);
        if (layer == null) {
            throw new GisBizException(GisErrorCode.LAYER_NOT_FOUND, "图层不存在或已停用");
        }
        String table = layer.getTableName();
        if (table == null || table.isBlank()) {
            throw new GisBizException(GisErrorCode.LAYER_NOT_FOUND,
                    "图层尚未关联物理表，请先完成数据导入");
        }
        // 表名白名单校验（防注入，§6.9 与 §9.5）
        registrationService.assertIdentifier(table);

        GisFeatureSaveResult result = new GisFeatureSaveResult();
        for (int i = 0; i < features.size(); i++) {
            GisFeatureVo vo = features.get(i);
            try {
                applyOne(table, layer.getSrid() == null ? 4490 : layer.getSrid(), vo, i, result);
            } catch (GisBizException e) {
                result.addFailed(GisFeatureSaveResult.Item.failure(
                        i, e.getErrorCode().getCode(), e.resolveMessage()));
            } catch (RuntimeException e) {
                log.warn("要素保存失败（第 {} 条）：{}", i, e.getMessage());
                result.addFailed(GisFeatureSaveResult.Item.failure(
                        i, GisErrorCode.TASK_EXECUTE_FAILED.getCode(),
                        e.getMessage() == null ? "保存失败" : e.getMessage()));
            }
        }
        log.info("批量保存要素：layer={} 新增 {} 更新 {} 失败 {}",
                layer.getLayerCode(), result.getSaved(), result.getUpdated(), result.getFailed());
        return result;
    }

    /**
     * 处理单条要素保存。
     *
     * @param table 物理表
     * @param srid  坐标系
     * @param vo    要素
     * @param index 序号
     * @param result 结果累计
     */
    private void applyOne(String table, int srid, GisFeatureVo vo, int index,
                          GisFeatureSaveResult result) {
        String op = vo.getOp() == null ? "UPSERT" : vo.getOp().toUpperCase(java.util.Locale.ROOT);
        switch (op) {
            case "INSERT":
            case "UPSERT":
                doInsertOrUpsert(table, srid, vo, index, result);
                break;
            case "UPDATE":
                doUpdate(table, srid, vo, index, result);
                break;
            case "DELETE":
                doDelete(table, vo, index, result);
                break;
            default:
                throw new GisBizException(GisErrorCode.ENUM_INVALID, "未知操作类型：" + op);
        }
    }

    /**
     * INSERT / UPSERT。
     *
     * @param table  表
     * @param srid   坐标系
     * @param vo     要素
     * @param index  序号
     * @param result 结果
     */
    private void doInsertOrUpsert(String table, int srid, GisFeatureVo vo, int index,
                                  GisFeatureSaveResult result) {
        String uuid = vo.getFeatureUuid();
        // UPSERT 且 UUID 已存在 → 转 UPDATE
        if (uuid != null && !uuid.isBlank() && existsByUuid(table, uuid)) {
            doUpdate(table, srid, vo, index, result);
            return;
        }
        Geometry geom = parseGeometry(vo.getGeometry(), srid);
        if (geom == null || geom.isEmpty()) {
            throw new GisBizException(GisErrorCode.GEOMETRY_EMPTY_OR_OUT_OF_BOUNDS, "几何为空");
        }
        if (uuid == null || uuid.isBlank()) {
            uuid = UUID.randomUUID().toString();
        }
        String sql = "insert into " + table
                + " (feature_uuid, geom, props, version, create_time) "
                + "values (cast(? as uuid), ST_GeomFromText(?, " + srid + "), cast(? as jsonb), 1, now()) "
                + "returning fid";
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid);
            ps.setString(2, geom.toText());
            // jsonb 参数必须用 Types.OTHER：JDBC URL 配了 stringtype=unspecified，
            // 普通 setString 会让 PostgreSQL 报 "could not determine data type of parameter"
            ps.setObject(3, toJson(vo.getProperties()), java.sql.Types.OTHER);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                result.addSaved(GisFeatureSaveResult.Item.success(index, uuid, rs.getLong(1), 1));
            }
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.TASK_EXECUTE_FAILED,
                    "要素写入失败：" + rootMessage(e));
        }
    }

    /**
     * UPDATE（版本乐观锁）。
     *
     * @param table  表
     * @param srid   坐标系
     * @param vo     要素
     * @param index  序号
     * @param result 结果
     */
    private void doUpdate(String table, int srid, GisFeatureVo vo, int index,
                          GisFeatureSaveResult result) {
        String uuid = vo.getFeatureUuid();
        if (uuid == null || uuid.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "UPDATE 需要 featureUuid");
        }
        Integer expectedVersion = vo.getVersion();
        if (expectedVersion == null) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "UPDATE 需要 version（乐观锁）");
        }

        StringBuilder sql = new StringBuilder("update ").append(table).append(" set version = version + 1");
        List<Object> params = new ArrayList<>();
        Geometry geom = vo.getGeometry() == null ? null : parseGeometry(vo.getGeometry(), srid);
        if (geom != null && !geom.isEmpty()) {
            sql.append(", geom = ST_GeomFromText(?, ").append(srid).append(")");
            params.add(geom.toText());
        }
        boolean hasProps = vo.getProperties() != null && !vo.getProperties().isEmpty();
        if (hasProps) {
            // 属性合并：保留既有键，覆盖提交的键（jsonb || 运算符）
            sql.append(", props = props || cast(? as jsonb)");
            params.add(toJson(vo.getProperties()));
        }
        sql.append(", update_time = now() where feature_uuid = cast(? as uuid) and version = ?");
        params.add(uuid);
        params.add(expectedVersion);

        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            if (geom != null && !geom.isEmpty()) {
                ps.setString(idx++, geom.toText());
            }
            if (hasProps) {
                // 同 insert：jsonb 用 Types.OTHER
                ps.setObject(idx++, toJson(vo.getProperties()), java.sql.Types.OTHER);
            }
            ps.setString(idx++, uuid);
            ps.setInt(idx, expectedVersion);
            int n = ps.executeUpdate();
            if (n == 0) {
                // 区分"不存在"与"版本冲突"
                if (!existsByUuid(table, uuid)) {
                    throw new GisBizException(GisErrorCode.FEATURE_NOT_FOUND, "要素不存在：" + uuid);
                }
                throw new GisBizException(GisErrorCode.CONCURRENT_CONFLICT,
                        "版本冲突，要素已被他人修改（期望 version=" + expectedVersion + "）");
            }
            result.addUpdated(GisFeatureSaveResult.Item.success(index, uuid, null, expectedVersion + 1));
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.TASK_EXECUTE_FAILED,
                    "要素更新失败：" + rootMessage(e));
        }
    }

    /**
     * DELETE（逻辑删除）。
     *
     * @param table  表
     * @param vo     要素
     * @param index  序号
     * @param result 结果
     */
    private void doDelete(String table, GisFeatureVo vo, int index, GisFeatureSaveResult result) {
        String uuid = vo.getFeatureUuid();
        if (uuid == null || uuid.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "DELETE 需要 featureUuid");
        }
        String sql = "update " + table
                + " set del_flag = '2', version = version + 1, update_time = now() "
                + "where feature_uuid = cast(? as uuid) and del_flag <> '2'";
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid);
            int n = ps.executeUpdate();
            if (n == 0) {
                throw new GisBizException(GisErrorCode.FEATURE_NOT_FOUND, "要素不存在：" + uuid);
            }
            result.addUpdated(GisFeatureSaveResult.Item.success(index, uuid, null, null));
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.TASK_EXECUTE_FAILED,
                    "要素删除失败：" + rootMessage(e));
        }
    }

    /**
     * 分页查询要素（API-502）。
     *
     * @param layerId 图层 ID
     * @param limit   条数
     * @param offset  偏移
     * @return 要素列表
     */
    @DataSource(DataSourceType.SLAVE)
    public List<GisFeatureVo> page(Long layerId, int limit, int offset) {
        GisLayer layer = requireLayer(layerId);
        String table = layer.getTableName();
        registrationService.assertIdentifier(table);
        String sql = "select fid, feature_uuid, ST_AsGeoJSON(geom) as gj, props, version "
                + "from " + table + " where del_flag = '0' order by fid limit ? offset ?";
        List<GisFeatureVo> list = new ArrayList<>();
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            ps.setInt(2, offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(readRow(rs));
                }
            }
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_QUERY_FAILED,
                    "要素查询失败：" + rootMessage(e));
        }
        return list;
    }

    /**
     * 统计图层要素数。
     *
     * <p>供 SPI-02 {@code count} 与要素分页总数使用；走与分页相同的表名白名单校验，
     * 不接受未登记的物理表名（§9.5）。</p>
     *
     * @param layerId 图层 ID
     * @return 未删除的要素数
     */
    @DataSource(DataSourceType.SLAVE)
    public Long count(Long layerId) {
        GisLayer layer = requireLayer(layerId);
        String table = layer.getTableName();
        registrationService.assertIdentifier(table);
        String sql = "select count(*) from " + table + " where del_flag = '0'";
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getLong(1);
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_QUERY_FAILED,
                    "要素计数失败：" + rootMessage(e));
        }
    }

    /**
     * 按 UUID 查询要素（API-503）。
     *
     * @param layerId     图层 ID
     * @param featureUuid 要素 UUID
     * @return 要素
     */
    @DataSource(DataSourceType.SLAVE)
    public GisFeatureVo getByUuid(Long layerId, String featureUuid) {
        GisLayer layer = requireLayer(layerId);
        String table = layer.getTableName();
        registrationService.assertIdentifier(table);
        String sql = "select fid, feature_uuid, ST_AsGeoJSON(geom) as gj, props, version "
                + "from " + table + " where feature_uuid = cast(? as uuid) and del_flag = '0'";
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, featureUuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new GisBizException(GisErrorCode.FEATURE_NOT_FOUND, "要素不存在：" + featureUuid);
                }
                return readRow(rs);
            }
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_QUERY_FAILED,
                    "要素查询失败：" + rootMessage(e));
        }
    }

    /**
     * 删除要素（API-505）。
     *
     * @param layerId     图层 ID
     * @param featureUuid 要素 UUID
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    public int delete(Long layerId, String featureUuid) {
        GisFeatureVo vo = new GisFeatureVo();
        vo.setFeatureUuid(featureUuid);
        GisFeatureSaveResult r = new GisFeatureSaveResult();
        GisLayer layer = requireLayer(layerId);
        String table = layer.getTableName();
        registrationService.assertIdentifier(table);
        doDelete(table, vo, 0, r);
        return 1;
    }

    /**
     * 几何质量校验（API-507）。
     *
     * <p>依据 §4.7 表 4-7：逐要素跑八条规则，阻断级（空几何/越界/类型不符）
     * 拒绝入库，警告级（自相交/未闭合/重复点/零长度/精度）自动修复并计数。</p>
     *
     * <p>本接口只<b>报告</b>校验结果，不写库（修复结果供前端预览与用户确认后再保存）。</p>
     *
     * @param layerId 图层 ID
     * @return 校验结果
     */
    @DataSource(DataSourceType.SLAVE)
    public com.ruoyi.gis.spatial.geom.GeometryValidator.ValidationResult validateGeometry(Long layerId) {
        GisLayer layer = requireLayer(layerId);
        String table = layer.getTableName();
        registrationService.assertIdentifier(table);
        String sql = "select ST_AsText(geom) as wkt from " + table
                + " where del_flag = '0' and geom is not null order by fid";
        java.util.List<org.locationtech.jts.geom.Geometry> geoms = new java.util.ArrayList<>();
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            try (ResultSet rs = ps.executeQuery()) {
                org.locationtech.jts.io.WKTReader reader = new org.locationtech.jts.io.WKTReader();
                while (rs.next()) {
                    String wkt = rs.getString("wkt");
                    if (wkt == null || wkt.isBlank()) {
                        geoms.add(null);
                        continue;
                    }
                    try {
                        geoms.add(reader.read(wkt));
                    } catch (org.locationtech.jts.io.ParseException e) {
                        log.warn("几何 WKT 解析失败：{}", e.getMessage());
                        geoms.add(null);
                    }
                }
            }
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_QUERY_FAILED,
                    "几何读取失败：" + rootMessage(e));
        }
        return geometryValidator.validate(geoms, layer.getGeometryType());
    }

    /**
     * 读取结果行。
     *
     * @param rs 结果集
     * @return 要素
     * @throws SQLException 读取失败
     */
    private GisFeatureVo readRow(ResultSet rs) throws SQLException {
        GisFeatureVo vo = new GisFeatureVo();
        vo.setFid(rs.getLong("fid"));
        vo.setFeatureUuid(rs.getString("feature_uuid"));
        vo.setVersion(rs.getInt("version"));
        String gj = rs.getString("gj");
        if (gj != null) {
            try {
                Geometry geom = new GeometryJSON().read(new StringReader(gj));
                vo.setGeometry(geoJsonMap(geom));
            } catch (Exception e) {
                // 几何解析失败不阻断属性读取
                log.warn("要素几何解析失败：{}", e.getMessage());
            }
        }
        String props = rs.getString("props");
        if (props != null && !props.isBlank()) {
            vo.setProperties(new com.alibaba.fastjson2.JSONObject(
                    com.alibaba.fastjson2.JSON.parseObject(props)));
        }
        return vo;
    }

    /**
     * JTS 几何转 GeoJSON Map。
     *
     * @param geom 几何
     * @return GeoJSON 结构
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> geoJsonMap(Geometry geom) {
        // GeometryJSON.toString 输出标准 GeoJSON 几何对象（{type, coordinates}）
        String json = new GeometryJSON().toString(geom);
        return com.alibaba.fastjson2.JSON.parseObject(json);
    }

    /**
     * 解析 GeoJSON 为 JTS 几何。
     *
     * @param map  GeoJSON 结构
     * @param srid 坐标系
     * @return 几何
     */
    private Geometry parseGeometry(Map<String, Object> map, int srid) {
        if (map == null) {
            return null;
        }
        try {
            String json = com.alibaba.fastjson2.JSON.toJSONString(map);
            Geometry geom = new GeometryJSON().read(new StringReader(json));
            geom.setSRID(srid);
            return geom;
        } catch (Exception e) {
            throw new GisBizException(GisErrorCode.GEOMETRY_FORMAT_INVALID,
                    "几何格式非法：" + e.getMessage());
        }
    }

    /**
     * 判断要素是否存在。
     *
     * @param table 表
     * @param uuid  UUID
     * @return true 表示存在
     */
    private boolean existsByUuid(String table, String uuid) {
        String sql = "select 1 from " + table
                + " where feature_uuid = cast(? as uuid) and del_flag = '0' limit 1";
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_QUERY_FAILED,
                    "要素存在性校验失败：" + rootMessage(e));
        }
    }

    /**
     * 取图层，不存在抛 2007。
     *
     * @param layerId 图层 ID
     * @return 图层
     */
    private GisLayer requireLayer(Long layerId) {
        GisLayer layer = layerMapper.selectLayerById(layerId);
        if (layer == null) {
            throw new GisBizException(GisErrorCode.LAYER_NOT_FOUND, "图层不存在或已停用");
        }
        if (layer.getTableName() == null || layer.getTableName().isBlank()) {
            throw new GisBizException(GisErrorCode.LAYER_NOT_FOUND, "图层尚未关联物理表");
        }
        return layer;
    }

    /**
     * 属性 Map 转 JSON。
     *
     * @param props 属性
     * @return JSON 字符串
     */
    private String toJson(Map<String, Object> props) {
        return props == null ? "{}" : com.alibaba.fastjson2.JSON.toJSONString(props);
    }

    /**
     * 取异常根因消息。
     *
     * @param e 异常
     * @return 消息
     */
    private String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
    }

    /**
     * 打开 PostgreSQL 连接。
     *
     * @return 连接
     * @throws SQLException 失败
     */
    private Connection openSlave() throws SQLException {
        String previous = com.ruoyi.framework.datasource.DynamicDataSourceContextHolder.getDataSourceType();
        com.ruoyi.framework.datasource.DynamicDataSourceContextHolder.setDataSourceType(
                com.ruoyi.common.enums.DataSourceType.SLAVE.name());
        try {
            return dataSource.getConnection();
        } finally {
            if (previous == null) {
                com.ruoyi.framework.datasource.DynamicDataSourceContextHolder.clearDataSourceType();
            } else {
                com.ruoyi.framework.datasource.DynamicDataSourceContextHolder.setDataSourceType(previous);
            }
        }
    }
}