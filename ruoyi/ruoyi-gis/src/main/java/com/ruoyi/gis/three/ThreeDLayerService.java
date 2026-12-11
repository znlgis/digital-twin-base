package com.ruoyi.gis.three;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisLayer;
import com.ruoyi.gis.mapper.GisLayerMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 注意：不要 import javax.sql.DataSource —— 与 RuoYi 的 @DataSource 注解同名会歧义，
// 数据源字段用全限定名 javax.sql.DataSource 声明
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 三维图层服务（WBS-P202 / WBS-P206 / WBS-P212）。
 *
 * <p>依据：详细设计 §8.6 步骤 8（登记元数据）、§8.7 表 8-11（BIM 产物存储）、
 * §8.6 表 8-10（异常分支）。</p>
 *
 * <h3>三维图层与二维图层的差异</h3>
 * 三维图层没有物理要素表（{@code table_name} 为空），数据以 <b>3D Tiles 目录</b>形式
 * 存在 {@code /data/3dtiles/{layerCode}/}。因此元数据承载在
 * {@code gis_layer.meta_json}，包含 tilesetPath / center / accuracy / version /
 * floors（BIM）/ components（BIM）/ anchor（BIM）。</p>
 *
 * <h3>加载前的可用性检查（§8.6 表 8-10 与 §12 故障处置）</h3>
 * 前端加载 3D Tiles 前必须确认 tileset.json 可访问且合法；
 * 本服务提供 {@link #checkTileset} 供前端在加载前调用，
 * 避免"白屏 + 无提示"这种最难排查的故障形态。
 *
 * @author 项目实施组
 */
@Service
public class ThreeDLayerService {

    private static final Logger log = LoggerFactory.getLogger(ThreeDLayerService.class);

    /** 支持的三维图层类型 */
    private static final List<String> THREE_D_TYPES = List.of("OSGB", "BIM", "TERRAIN");

    private final javax.sql.DataSource dataSource;
    private final GisLayerMapper layerMapper;
    private final TilesetValidator tilesetValidator;

    @org.springframework.beans.factory.annotation.Value("${gis.data.root:/data}")
    private String dataRoot;

    public ThreeDLayerService(javax.sql.DataSource dataSource, GisLayerMapper layerMapper,
                              TilesetValidator tilesetValidator) {
        this.dataSource = dataSource;
        this.layerMapper = layerMapper;
        this.tilesetValidator = tilesetValidator;
    }

    /**
     * 登记三维图层元数据（§8.6 步骤 8 / §8.7 表 8-11）。
     *
     * @param layerId 图层 ID
     * @param meta    元数据（center/captureTime/accuracy/version/tilesetPath/floors/components/anchor）
     * @return 影响行数
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public int registerMetadata(Long layerId, Map<String, Object> meta) {
        GisLayer layer = layerMapper.selectLayerById(layerId);
        if (layer == null) {
            throw new GisBizException(GisErrorCode.LAYER_NOT_FOUND, "图层不存在");
        }
        if (layer.getLayerType() == null || !THREE_D_TYPES.contains(layer.getLayerType())) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID,
                    "该图层不是三维图层（当前类型 " + layer.getLayerType() + "）");
        }
        String json = com.alibaba.fastjson2.JSON.toJSONString(meta == null ? Map.of() : meta);
        String sql = "update gis_layer set meta_json = cast(? as jsonb), update_time = now() "
                + "where layer_id = ? and del_flag = '0'";
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, json, java.sql.Types.OTHER);
            ps.setLong(2, layerId);
            int n = ps.executeUpdate();
            log.info("三维图层元数据登记：layer={} -> {}", layerId, json);
            return n;
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.TASK_EXECUTE_FAILED,
                    "元数据登记失败：" + rootMessage(e));
        }
    }

    /**
     * 查询三维图层列表（WBS-P206）。
     *
     * @return 三维图层列表
     */
    @DataSource(DataSourceType.SLAVE)
    public List<Map<String, Object>> listThreeDLayers() {
        // catalog_id 与 sort_order 必须带出：门户图层树按管理端目录分组排序，
        // 三维图层若不返回这两个字段，会全部落进「未分类」且顺序不受管理端控制。
        String sql = "select layer_id, catalog_id, layer_name, layer_code, layer_type, srid, status, sort_order, "
                + "cast(meta_json as text) as meta from gis_layer "
                + "where del_flag = '0' and layer_type in ('OSGB','BIM','TERRAIN') "
                + "order by catalog_id, sort_order, layer_id";
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("layerId", rs.getLong("layer_id"));
                m.put("catalogId", rs.getObject("catalog_id") == null ? null : rs.getLong("catalog_id"));
                m.put("sortOrder", rs.getObject("sort_order") == null ? null : rs.getInt("sort_order"));
                m.put("layerName", rs.getString("layer_name"));
                m.put("layerCode", rs.getString("layer_code"));
                m.put("layerType", rs.getString("layer_type"));
                m.put("srid", rs.getInt("srid"));
                m.put("status", rs.getString("status"));
                String meta = rs.getString("meta");
                if (meta != null && !meta.isBlank()) {
                    m.put("meta", com.alibaba.fastjson2.JSON.parseObject(meta));
                }
                out.add(m);
            }
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_QUERY_FAILED,
                    "三维图层查询失败：" + rootMessage(e));
        }
        return out;
    }

    /**
     * 检查 3D Tiles 是否可加载（§8.6 表 8-10 与 §12 故障处置）。
     *
     * <p>前端加载前调用，避免"白屏无提示"。</p>
     *
     * @param layerCode 图层编码
     * @return 检查结果（可用性、tile 数、错误明细）
     */
    public Map<String, Object> checkTileset(String layerCode) {
        Map<String, Object> r = new LinkedHashMap<>();
        Path dir = Path.of(dataRoot, "3dtiles", layerCode);
        Path tileset = dir.resolve("tileset.json");
        if (!Files.exists(tileset)) {
            r.put("available", false);
            r.put("reason", "tileset.json 不存在，3D Tiles 产物可能未转换或已被清理");
            r.put("path", dir.toString());
            return r;
        }
        TilesetValidator.Result vr = tilesetValidator.validate(tileset);
        r.put("available", vr.isPassed());
        r.put("tileCount", vr.getTileCount());
        r.put("contentCount", vr.getContentCount());
        r.put("errors", vr.getErrors());
        r.put("warnings", vr.getWarnings());
        if (!vr.isPassed()) {
            r.put("reason", "3D Tiles 产物不合法：" + String.join("；", vr.getErrors()));
        }
        return r;
    }

    /**
     * 读取 BIM 楼层列表（§8.7 表 8-11：楼层列表存于图元数据的 floors 字段）。
     *
     * @param layerId 图层 ID
     * @return 楼层列表
     */
    @DataSource(DataSourceType.SLAVE)
    public List<Object> listFloors(Long layerId) {
        String sql = "select cast(meta_json as text) as meta from gis_layer "
                + "where layer_id = ? and del_flag = '0' and layer_type = 'BIM'";
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, layerId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new GisBizException(GisErrorCode.LAYER_NOT_FOUND, "BIM 图层不存在");
                }
                String meta = rs.getString("meta");
                if (meta == null || meta.isBlank()) {
                    return List.of();
                }
                var obj = com.alibaba.fastjson2.JSON.parseObject(meta);
                var floors = obj.getJSONArray("floors");
                return floors == null ? List.of() : new ArrayList<>(floors);
            }
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_QUERY_FAILED,
                    "楼层查询失败：" + rootMessage(e));
        }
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
}
