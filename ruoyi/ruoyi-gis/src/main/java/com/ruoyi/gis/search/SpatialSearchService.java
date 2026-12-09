package com.ruoyi.gis.search;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.WKTReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 空间关系检索（API-702 / 705 / 706 / 707）。
 *
 * <p>依据：详细设计表 6-7 与代码 6-11。这四类都涉及几何运算，
 * 安全要点与 §9.5 一致：<b>几何文本必须先经 JTS 解析验证</b>，
 * 再以参数传入 {@code ST_GeomFromText}，绝不拼接。</p>
 *
 * <h3>超限语义（表 6-7 + 代码 6-11）</h3>
 * 命中数超过上限时返回 <b>2017</b> 且<b>不返回部分结果</b>。
 * 这一点在代码 6-11 的注释里写得很清楚：「不返回部分结果，避免误判」——
 * 用户看到 20 条会以为是全部，实际有 8000 条，这种误导比报错更有害。
 *
 * @author 项目实施组
 */
@Service
public class SpatialSearchService {

    private static final Logger log = LoggerFactory.getLogger(SpatialSearchService.class);

    /** 返回上限（表 6-7） */
    private static final int LIMIT_BUSINESS = 5000;
    private static final int LIMIT_WITHIN = 5000;
    private static final int LIMIT_OVERLAY = 2000;
    private static final int LIMIT_BUFFER = 2000;

    /** 允许的空间关系（§9.5：白名单，不拼接用户输入） */
    private static final Map<String, String> RELATIONS = Map.of(
            "intersects", "ST_Intersects",
            "within", "ST_Within",
            "contains", "ST_Contains"
    );

    private final SearchService searchService;

    public SpatialSearchService(SearchService searchService) {
        this.searchService = searchService;
    }

    /**
     * 系统数据检索（API-702）。
     *
     * <p>按图层模板生成 WHERE，逐图层查询。conditions 为字段等值/范围条件，
     * <b>字段名必须白名单校验</b>（来自图层字段定义）。</p>
     *
     * @param theme      主题（可选，按图层类型过滤）
     * @param conditions 条件列表 [{field, op, value}]
     * @param layerIds   图层 ID 列表
     * @return 检索结果（超限 2017）
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> searchBusiness(String theme, List<Map<String, Object>> conditions,
                                              List<Long> layerIds) {
        List<Map<String, Object>> layers = searchService.query(
                "select layer_id, layer_name, layer_code, table_name from gis_layer "
                        + "where del_flag = '0' and table_name is not null and layer_type = 'VECTOR' "
                        + "order by layer_id", List.of());

        List<Map<String, Object>> hits = new ArrayList<>();
        int scanned = 0;
        for (Map<String, Object> l : layers) {
            long lid = ((Number) l.get("layer_id")).longValue();
            if (layerIds != null && !layerIds.isEmpty() && !layerIds.contains(lid)) {
                continue;
            }
            String table = String.valueOf(l.get("table_name"));
            searchService.assertIdentifier(table);

            StringBuilder sql = new StringBuilder(
                    "select fid, feature_uuid, cast(props as text) as props, "
                            + "ST_AsText(geom) as wkt from " + table + " where del_flag = '0'");
            List<Object> params = new ArrayList<>();
            buildConditions(sql, params, conditions);

            // 先查上限 +1，命中超限即 2017，不返回部分结果
            sql.append(" limit ?");
            params.add(LIMIT_BUSINESS + 1);
            List<Map<String, Object>> rows;
            try {
                rows = searchService.query(sql.toString(), params);
            } catch (RuntimeException e) {
                log.warn("系统数据检索跳过图层 {}：{}", table, e.getMessage());
                continue;
            }
            scanned += rows.size();
            for (Map<String, Object> r : rows) {
                if (hits.size() >= LIMIT_BUSINESS) {
                    throw new GisBizException(GisErrorCode.SEARCH_OVERFLOW,
                            "检索命中超过上限 " + LIMIT_BUSINESS + " 条，请缩小条件范围");
                }
                r.put("layerId", lid);
                r.put("layerCode", l.get("layer_code"));
                r.put("layerName", l.get("layer_name"));
                hits.add(r);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", hits.size());
        result.put("items", hits);
        result.put("scanned", scanned);
        return result;
    }

    /**
     * 绘制范围检索（API-705）。
     *
     * <p>WKT 先经 JTS 解析验证（防几何文本攻击，§9.5），
     * 再以参数传给 {@code ST_GeomFromText}。</p>
     *
     * @param wkt      检索范围 WKT
     * @param relation intersects / within / contains
     * @param layerIds 图层 ID 列表
     * @return 检索结果
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> searchWithin(String wkt, String relation, List<Long> layerIds) {
        String geomWkt = validateWkt(wkt);
        String rel = relation == null || relation.isBlank() ? "intersects" : relation.toLowerCase(java.util.Locale.ROOT);
        String stFunc = RELATIONS.get(rel);
        if (stFunc == null) {
            throw new GisBizException(GisErrorCode.ENUM_INVALID,
                    "relation 只能为 " + String.join(" / ", RELATIONS.keySet()));
        }
        return collectByGeometry(stFunc, geomWkt, layerIds, LIMIT_WITHIN);
    }

    /**
     * 缓冲区检索（API-707）。
     *
     * <p>依据代码 6-11：{@code radius} 单位米，用 {@code ST_DWithin} 转 geography
     * 以保证距离精度（在 4490 经纬度下直接算度会严重失真）。</p>
     *
     * @param core    核心几何 GeoJSON 或 WKT
     * @param radius  缓冲半径（米）
     * @param layerIds 图层 ID 列表
     * @return 检索结果
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> searchBuffer(String core, Double radius, List<Long> layerIds) {
        if (radius == null || radius <= 0) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "radius 必须大于 0（单位：米）");
        }
        if (radius > 50000) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID,
                    "radius 上限 50000 米，过大会导致检索超时");
        }
        String geomWkt = validateWkt(core);
        // ST_DWithin 用 geography 转换保证米制精度
        return collectByGeometryCustom(
                "ST_DWithin(t.geom::geography, ST_GeomFromText(?, 4490)::geography, ?)",
                geomWkt, radius, layerIds, LIMIT_BUFFER);
    }

    /**
     * 叠加关联检索（API-706）。
     *
     * <p>主图层与关联图层做空间关联（intersects/within），
     * 返回两侧要素对。上限 2000（表 6-7）。</p>
     *
     * @param primaryLayerId   主图层
     * @param relatedLayerIds  关联图层
     * @param joinType         关联方式：intersects / within
     * @return 关联结果
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> searchOverlay(Long primaryLayerId, List<Long> relatedLayerIds,
                                             String joinType) {
        if (primaryLayerId == null) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "primaryLayerId 不能为空");
        }
        if (relatedLayerIds == null || relatedLayerIds.isEmpty()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "relatedLayerIds 不能为空");
        }
        String rel = joinType == null || joinType.isBlank() ? "intersects"
                : joinType.toLowerCase(java.util.Locale.ROOT);
        String stFunc = RELATIONS.get(rel);
        if (stFunc == null) {
            throw new GisBizException(GisErrorCode.ENUM_INVALID, "joinType 只能为 intersects / within");
        }

        Map<String, Object> primary = layerOf(primaryLayerId);
        List<Map<String, Object>> pairs = new ArrayList<>();
        for (Long rid : relatedLayerIds) {
            Map<String, Object> related = layerOf(rid);
            String pt = String.valueOf(primary.get("table_name"));
            String rt = String.valueOf(related.get("table_name"));
            searchService.assertIdentifier(pt);
            searchService.assertIdentifier(rt);
            String sql = "select a.feature_uuid as primary_uuid, b.feature_uuid as related_uuid, "
                    + "ST_AsText(a.geom) as primary_wkt "
                    + "from " + pt + " a, " + rt + " b "
                    + "where a.del_flag = '0' and b.del_flag = '0' "
                    + "and " + stFunc + "(a.geom, b.geom) limit ?";
            List<Map<String, Object>> rows;
            try {
                rows = searchService.query(sql, List.of(LIMIT_OVERLAY + 1));
            } catch (RuntimeException e) {
                log.warn("叠加检索跳过 {} × {}：{}", pt, rt, e.getMessage());
                continue;
            }
            if (rows.size() > LIMIT_OVERLAY) {
                throw new GisBizException(GisErrorCode.SEARCH_OVERFLOW,
                        "叠加命中超过上限 " + LIMIT_OVERLAY + " 对，请缩小图层范围");
            }
            for (Map<String, Object> r : rows) {
                r.put("primaryLayerId", primaryLayerId);
                r.put("relatedLayerId", rid);
                pairs.add(r);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", pairs.size());
        result.put("items", pairs);
        return result;
    }

    /* ---------------------------------------------------------- 内部工具 */

    /**
     * 通用几何条件检索。
     *
     * @param stFunc   空间函数名（已白名单）
     * @param wkt      几何 WKT
     * @param layerIds 图层 ID
     * @param limit    上限
     * @return 结果
     */
    private Map<String, Object> collectByGeometry(String stFunc, String wkt,
                                                  List<Long> layerIds, int limit) {
        return collectByGeometryCustom(stFunc + "(t.geom, ST_GeomFromText(?, 4490))",
                wkt, null, layerIds, limit);
    }

    /**
     * 自定义空间条件的检索（供缓冲区的 ST_DWithin 使用）。
     *
     * @param condition 空间条件 SQL（含 ? 占位符，函数名已白名单）
     * @param wkt       几何 WKT
     * @param extra     额外参数（缓冲半径，可为 null）
     * @param layerIds  图层 ID
     * @param limit     上限
     * @return 结果
     */
    private Map<String, Object> collectByGeometryCustom(String condition, String wkt,
                                                        Double extra, List<Long> layerIds,
                                                        int limit) {
        List<Map<String, Object>> layers = searchService.query(
                "select layer_id, layer_name, layer_code, table_name from gis_layer "
                        + "where del_flag = '0' and table_name is not null and layer_type = 'VECTOR' "
                        + "order by layer_id", List.of());
        List<Map<String, Object>> hits = new ArrayList<>();
        for (Map<String, Object> l : layers) {
            long lid = ((Number) l.get("layer_id")).longValue();
            if (layerIds != null && !layerIds.isEmpty() && !layerIds.contains(lid)) {
                continue;
            }
            String table = String.valueOf(l.get("table_name"));
            searchService.assertIdentifier(table);
            String sql = "select t.feature_uuid, cast(t.props as text) as props, "
                    + "ST_AsText(t.geom) as wkt from " + table + " t "
                    + "where t.del_flag = '0' and " + condition + " limit ?";
            List<Object> params = new ArrayList<>();
            params.add(wkt);
            if (extra != null) {
                params.add(extra);
            }
            params.add(limit + 1);
            List<Map<String, Object>> rows;
            try {
                rows = searchService.query(sql, params);
            } catch (RuntimeException e) {
                log.warn("空间检索跳过图层 {}：{}", table, e.getMessage());
                continue;
            }
            if (rows.size() > limit) {
                throw new GisBizException(GisErrorCode.SEARCH_OVERFLOW,
                        "检索命中超过上限 " + limit + " 条，请缩小范围或提高筛选精度");
            }
            for (Map<String, Object> r : rows) {
                r.put("layerId", lid);
                r.put("layerCode", l.get("layer_code"));
                r.put("layerName", l.get("layer_name"));
                hits.add(r);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", hits.size());
        result.put("items", hits);
        return result;
    }

    /**
     * 校验 WKT 并返回规范化文本（§9.5：几何文本攻击靠 JTS 校验防）。
     *
     * @param wkt WKT 或 GeoJSON
     * @return 规范化 WKT
     */
    String validateWkt(String wkt) {
        if (wkt == null || wkt.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "几何不能为空");
        }
        String trimmed = wkt.trim();
        // GeoJSON 形式也接受：{type, coordinates}
        if (trimmed.startsWith("{")) {
            try {
                Geometry g = new org.geotools.geojson.geom.GeometryJSON()
                        .read(new java.io.StringReader(trimmed));
                if (g == null || g.isEmpty()) {
                    throw new GisBizException(GisErrorCode.GEOMETRY_EMPTY_OR_OUT_OF_BOUNDS, "几何为空");
                }
                return g.toText();
            } catch (GisBizException e) {
                throw e;
            } catch (Exception e) {
                throw new GisBizException(GisErrorCode.GEOMETRY_FORMAT_INVALID,
                        "GeoJSON 几何非法：" + e.getMessage());
            }
        }
        try {
            Geometry g = new WKTReader().read(trimmed);
            if (g == null || g.isEmpty()) {
                throw new GisBizException(GisErrorCode.GEOMETRY_EMPTY_OR_OUT_OF_BOUNDS, "几何为空");
            }
            // 回写规范化 WKT，消除原始文本中的异常字符
            return g.toText();
        } catch (GisBizException e) {
            throw e;
        } catch (Exception e) {
            throw new GisBizException(GisErrorCode.GEOMETRY_FORMAT_INVALID,
                    "WKT 几何非法：" + e.getMessage());
        }
    }

    /**
     * 取图层元数据。
     *
     * @param layerId 图层 ID
     * @return 图层行
     */
    private Map<String, Object> layerOf(Long layerId) {
        List<Map<String, Object>> rows = searchService.query(
                "select layer_id, layer_name, layer_code, table_name from gis_layer "
                        + "where layer_id = ? and del_flag = '0'", List.of(layerId));
        if (rows.isEmpty()) {
            throw new GisBizException(GisErrorCode.LAYER_NOT_FOUND, "图层不存在：" + layerId);
        }
        Map<String, Object> l = rows.get(0);
        if (l.get("table_name") == null) {
            throw new GisBizException(GisErrorCode.LAYER_NOT_FOUND,
                    "图层未关联物理表：" + layerId);
        }
        return l;
    }

    /**
     * 根据条件列表拼接 WHERE（字段名白名单 + 值参数绑定，§9.5）。
     *
     * @param sql    SQL 构造器
     * @param params 参数收集
     * @param conds  条件列表
     */
    void buildConditions(StringBuilder sql, List<Object> params, List<Map<String, Object>> conds) {
        if (conds == null || conds.isEmpty()) {
            return;
        }
        // 条件字段必须是合法标识符（来自图层模板定义），且操作符走白名单
        Map<String, String> ops = Map.of(
                "eq", "=", "ne", "!=", "gt", ">", "gte", ">=", "lt", "<", "lte", "<=", "like", "like"
        );
        for (Map<String, Object> c : conds) {
            String field = c.get("field") == null ? null : String.valueOf(c.get("field"));
            String op = c.get("op") == null ? "eq" : String.valueOf(c.get("op"));
            Object value = c.get("value");
            if (field == null || value == null) {
                continue;
            }
            searchService.assertIdentifier(field.replaceAll("([A-Z])", "_$1").toLowerCase(java.util.Locale.ROOT));
            String sqlOp = ops.get(op);
            if (sqlOp == null) {
                throw new GisBizException(GisErrorCode.ENUM_INVALID, "不支持的比较操作：" + op);
            }
            // 属性存在 props 里，用 ->> 取值后按文本比较
            sql.append(" and props->>? ").append(sqlOp).append(" ?");
            params.add(field);
            params.add(String.valueOf(value));
        }
    }
}
