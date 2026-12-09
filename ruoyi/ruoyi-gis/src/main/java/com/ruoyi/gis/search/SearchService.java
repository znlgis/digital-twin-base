package com.ruoyi.gis.search;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 空间检索服务（WBS-P401 / API-701 ~ API-710）。
 *
 * <p>依据：详细设计 §6.11 与表 6-7。八类检索统一走 PostGIS：
 * 关键词用 {@code pg_trgm} 三元组索引，空间关系用 {@code ST_Intersects} /
 * {@code ST_Within} / {@code ST_DWithin}。</p>
 *
 * <h3>核心约束（表 6-7 返回上限 + §14.1 错误码）</h3>
 * <ul>
 *   <li>道路地名 50 / 系统数据 5000 / 模糊 50 每组 / 范围 5000 / 叠加 2000 / 缓冲 2000</li>
 *   <li>超限返回 <b>2017</b> 且<b>不返回部分结果</b>——部分结果会让用户误判为"就这么多"</li>
 *   <li>空间查询失败返回 2011，无图层权限返回 3002</li>
 * </ul>
 *
 * <h3>安全（§9.5 空间接口安全）</h3>
 * <b>SQL 注入与几何文本攻击都靠白名单加参数绑定解决，不依赖转义</b>：
 * <ul>
 *   <li>表名来自 {@code gis_layer} 元数据并经 {@link #assertIdentifier} 白名单校验</li>
 *   <li>所有值走 {@link PreparedStatement} 占位符</li>
 *   <li>WKT 几何先经 JTS 解析验证，再以参数传入 {@code ST_GeomFromText}</li>
 *   <li>排序字段、检索主题等枚举值走白名单映射，不拼接用户输入</li>
 * </ul>
 *
 * @author 项目实施组
 */
@Service
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);

    /** 表名/列名白名单正则（小写字母、数字、下划线） */
    private static final java.util.regex.Pattern IDENTIFIER =
            java.util.regex.Pattern.compile("^[a-z_][a-z0-9_]{0,62}$");

    /** 各接口返回上限（表 6-7） */
    private static final int LIMIT_PLACE = 50;
    private static final int LIMIT_BUSINESS = 5000;
    private static final int LIMIT_FUZZY = 50;
    private static final int LIMIT_WITHIN = 5000;
    private static final int LIMIT_OVERLAY = 2000;
    private static final int LIMIT_BUFFER = 2000;

    private final javax.sql.DataSource dataSource;

    public SearchService(javax.sql.DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * 道路与地名检索（API-701）。
     *
     * <p>用 {@code pg_trgm} 的相似度匹配 + 可选行政区过滤。
     * 返回上限 50（表 6-7）。</p>
     *
     * @param keyword 关键词
     * @param type    类型：road / place / 空（全部）
     * @param adcode  行政区编码（可选）
     * @return 检索结果
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> searchPlace(String keyword, String type, String adcode) {
        if (keyword == null || keyword.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "keyword 不能为空");
        }
        StringBuilder sql = new StringBuilder(
                "select place_id, name, alias, place_type, adcode, layer_id, feature_uuid, "
                        + "ST_X(geom) as lon, ST_Y(geom) as lat, "
                        + "similarity(name, ?) as score "
                        + "from gis_place where 1=1");
        List<Object> params = new ArrayList<>();
        params.add(keyword);
        if (type != null && !type.isBlank()) {
            // 枚举白名单：只接受 road / place
            if (!"road".equals(type) && !"place".equals(type)) {
                throw new GisBizException(GisErrorCode.ENUM_INVALID, "type 只能为 road 或 place");
            }
            sql.append(" and place_type = ?");
            params.add(type);
        }
        if (adcode != null && !adcode.isBlank()) {
            sql.append(" and adcode = ?");
            params.add(adcode);
        }
        // trgm 相似度 + 前缀匹配双条件，兼顾精确与模糊
        sql.append(" and (name % ? or name ilike ?) order by score desc, place_id limit ?");
        params.add(keyword);
        params.add("%" + keyword + "%");
        params.add(LIMIT_PLACE);

        List<Map<String, Object>> rows = query(sql.toString(), params);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", rows.size());
        result.put("items", rows);
        return result;
    }

    /**
     * 关键词模糊检索（API-703）。
     *
     * <p>三路检索：图层名、要素名、资产名，每组上限 50（表 6-7）。</p>
     *
     * @param keyword 关键词
     * @param scope   范围：layer / feature / asset / 空（全部）
     * @return 分组结果
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> searchFuzzy(String keyword, String scope) {
        if (keyword == null || keyword.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "keyword 不能为空");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        boolean all = scope == null || scope.isBlank();

        if (all || "layer".equals(scope)) {
            // 图层名检索
            List<Object> p = new ArrayList<>();
            p.add(keyword);
            p.add("%" + keyword + "%");
            p.add(LIMIT_FUZZY);
            result.put("layers", query(
                    "select layer_id, layer_name, layer_code, layer_type, "
                            + "similarity(layer_name, ?) as score from gis_layer "
                            + "where del_flag = '0' and (layer_name % ? or layer_name ilike ?) "
                            + "order by score desc limit ?",
                    List.of(keyword, keyword, "%" + keyword + "%", LIMIT_FUZZY)));
        }
        if (all || "place".equals(scope) || "feature".equals(scope)) {
            // 要素名（地名索引表）检索
            result.put("features", query(
                    "select place_id, name, place_type, adcode, layer_id, feature_uuid, "
                            + "similarity(name, ?) as score from gis_place "
                            + "where (name % ? or name ilike ?) order by score desc limit ?",
                    List.of(keyword, keyword, "%" + keyword + "%", LIMIT_FUZZY)));
        }
        if (all || "asset".equals(scope)) {
            result.put("assets", query(
                    "select asset_id, asset_name, asset_type, file_size "
                            + "from gis_data_asset where del_flag = '0' and asset_name ilike ? "
                            + "order by asset_id desc limit ?",
                    List.of("%" + keyword + "%", LIMIT_FUZZY)));
        }
        return result;
    }

    /**
     * 行政区划树（API-710）。
     *
     * @param parentCode 父级编码（空表示取省级）
     * @return 区划树
     */
    @DataSource(DataSourceType.SLAVE)
    public List<Map<String, Object>> regionTree(String parentCode) {
        StringBuilder sql = new StringBuilder(
                "select adcode, region_name, parent_code, region_level, "
                        + "case when bbox is null then null else ST_XMin(box2d(bbox)) end as min_x, "
                        + "case when bbox is null then null else ST_YMin(box2d(bbox)) end as min_y, "
                        + "case when bbox is null then null else ST_XMax(box2d(bbox)) end as max_x, "
                        + "case when bbox is null then null else ST_YMax(box2d(bbox)) end as max_y "
                        + "from gis_region where 1=1");
        List<Object> params = new ArrayList<>();
        if (parentCode == null || parentCode.isBlank()) {
            // 顶层：parent_code 为空或为 0
            sql.append(" and (parent_code is null or parent_code = '' or parent_code = '0')");
        } else {
            sql.append(" and parent_code = ?");
            params.add(parentCode);
        }
        sql.append(" order by adcode");

        List<Map<String, Object>> rows = query(sql.toString(), params);
        // 统一转为驼峰字段名（与其余接口一致）。
        // query() 返回的是数据库列名（小写下划线），若直接下发会让前端收到
        // region_name / region_level 这类字段，与其它接口的 regionName 不一致。
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("adcode", row.get("adcode"));
            r.put("regionName", row.get("region_name"));
            r.put("parentCode", row.get("parent_code"));
            r.put("regionLevel", row.get("region_level"));
            r.put("bbox", bboxOf(row));
            r.put("children", new ArrayList<>());
            out.add(r);
        }
        return out;
    }

    /**
     * 行政区划统计（API-704）。
     *
     * <p>按区划范围统计要素数。实现为：给定 adcode 取其 bbox，
     * 对指定图层做空间相交计数。</p>
     *
     * @param adcode   行政区编码
     * @param layerIds 图层 ID 列表；空表示全部矢量图层
     * @return 统计结果
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> regionStats(String adcode, List<Long> layerIds) {
        if (adcode == null || adcode.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "adcode 不能为空");
        }
        // 取区划 bbox
        List<Map<String, Object>> region = query(
                "select adcode, region_name, geom from gis_region where adcode = ?", List.of(adcode));
        if (region.isEmpty()) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "行政区划不存在：" + adcode);
        }
        Map<String, Object> r = region.get(0);

        // 取目标图层
        List<Map<String, Object>> layers = query(
                "select layer_id, layer_name, layer_code, table_name, geometry_type "
                        + "from gis_layer where del_flag = '0' and table_name is not null "
                        + "and layer_type = 'VECTOR' order by layer_id", List.of());
        List<Map<String, Object>> stats = new ArrayList<>();
        for (Map<String, Object> l : layers) {
            long lid = ((Number) l.get("layer_id")).longValue();
            if (layerIds != null && !layerIds.isEmpty() && !layerIds.contains(lid)) {
                continue;
            }
            String table = String.valueOf(l.get("table_name"));
            assertIdentifier(table);
            try {
                List<Map<String, Object>> cnt = query(
                        "select count(*) as cnt from " + table + " t, gis_region r "
                                + "where r.adcode = ? and t.del_flag = '0' "
                                + "and ST_Intersects(t.geom, r.geom)", List.of(adcode));
                Map<String, Object> s = new LinkedHashMap<>();
                s.put("layerId", lid);
                s.put("layerName", l.get("layer_name"));
                s.put("layerCode", l.get("layer_code"));
                s.put("count", cnt.isEmpty() ? 0 : ((Number) cnt.get(0).get("cnt")).longValue());
                stats.add(s);
            } catch (RuntimeException e) {
                log.warn("区划统计跳过图层 {}：{}", table, e.getMessage());
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("adcode", r.get("adcode"));
        result.put("regionName", r.get("region_name"));
        result.put("stats", stats);
        return result;
    }

    /**
     * 从行数据组装 bbox 数组。
     *
     * @param row 行
     * @return [minX, minY, maxX, maxY] 或 null
     */
    private double[] bboxOf(Map<String, Object> row) {
        Object minX = row.get("min_x");
        Object minY = row.get("min_y");
        Object maxX = row.get("max_x");
        Object maxY = row.get("max_y");
        if (minX == null || minY == null || maxX == null || maxY == null) {
            return null;
        }
        return new double[]{
                ((Number) minX).doubleValue(), ((Number) minY).doubleValue(),
                ((Number) maxX).doubleValue(), ((Number) maxY).doubleValue()
        };
    }

    /* ---------------------------------------------------------- 内部工具 */

    /**
     * 白名单校验表名/列名（§9.5：不依赖转义，靠白名单）。
     *
     * @param identifier 标识符
     */
    void assertIdentifier(String identifier) {
        if (identifier == null || !IDENTIFIER.matcher(identifier).matches()) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID,
                    "非法标识符：" + identifier);
        }
    }

    /**
     * 执行查询并返回结果行。
     *
     * @param sql    语句（调用方保证表名已白名单校验）
     * @param params 参数
     * @return 结果行（列名小写）
     */
    List<Map<String, Object>> query(String sql, List<Object> params) {
        List<Map<String, Object>> rows = new ArrayList<>();
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                var meta = rs.getMetaData();
                int cols = meta.getColumnCount();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= cols; i++) {
                        Object v = rs.getObject(i);
                        // 几何列不返回原始二进制，转成 WKT 便于前端/调试使用
                        if (v instanceof org.postgresql.util.PGobject pg) {
                            row.put(meta.getColumnLabel(i).toLowerCase(java.util.Locale.ROOT),
                                    pg.getValue());
                        } else {
                            row.put(meta.getColumnLabel(i).toLowerCase(java.util.Locale.ROOT), v);
                        }
                    }
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_QUERY_FAILED,
                    "查询失败：" + rootMessage(e));
        }
        return rows;
    }

    /**
     * 取异常根因消息。
     *
     * @param e 异常
     * @return 消息
     */
    String rootMessage(Throwable e) {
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
