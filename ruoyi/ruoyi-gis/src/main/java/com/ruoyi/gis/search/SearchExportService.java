package com.ruoyi.gis.search;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 检索结果导出与转图层（API-708 / API-709）。
 *
 * <p>依据：详细设计表 6-7 与 §8.3。两者都是"按原查询条件重新执行"，
 * 而不是把上一次的结果缓存下来——因为检索结果可能已经变化，
 * 缓存会导致导出的数据与用户看到的列表不一致。</p>
 *
 * @author 项目实施组
 */
@Service
public class SearchExportService {

    private static final Logger log = LoggerFactory.getLogger(SearchExportService.class);

    /** 导出上限 5000（表 6-7） */
    private static final int LIMIT_EXPORT = 5000;

    private final SearchService searchService;
    private final SpatialSearchService spatialSearchService;

    /** 数据源（转图层需要建表与写库） */
    private final javax.sql.DataSource dataSource;

    @Value("${gis.data.root:/data}")
    private String dataRoot;

    public SearchExportService(SearchService searchService,
                               SpatialSearchService spatialSearchService,
                               javax.sql.DataSource dataSource) {
        this.searchService = searchService;
        this.spatialSearchService = spatialSearchService;
        this.dataSource = dataSource;
    }

    /**
     * 导出结果（API-708）。
     *
     * <p>支持 CSV 与 GeoJSON。CSV 带 UTF-8 BOM（Excel 中文不乱码）。</p>
     *
     * @param queryType 查询类型：within / buffer / business / place
     * @param query     原查询条件
     * @param format    格式：CSV / GEOJSON
     * @return 导出文件信息
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> export(String queryType, Map<String, Object> query, String format) {
        if (queryType == null || queryType.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "queryType 不能为空");
        }
        // 按原条件重新执行检索（不缓存上次结果，避免数据漂移）
        Map<String, Object> hit = reExecute(queryType, query);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) hit.getOrDefault("items", List.of());
        if (items.size() > LIMIT_EXPORT) {
            throw new GisBizException(GisErrorCode.SEARCH_OVERFLOW,
                    "导出命中超过上限 " + LIMIT_EXPORT + " 条，请缩小检索范围");
        }
        String fmt = format == null ? "CSV" : format.toUpperCase(java.util.Locale.ROOT);
        Path file;
        try {
            file = newExportFile(fmt);
            if ("CSV".equals(fmt)) {
                writeCsv(file, items);
            } else if ("GEOJSON".equals(fmt)) {
                writeGeoJson(file, items);
            } else {
                throw new GisBizException(GisErrorCode.UNSUPPORTED_FORMAT,
                        "不支持的导出格式：" + fmt + "（支持 CSV / GEOJSON）");
            }
        } catch (IOException e) {
            throw new GisBizException(GisErrorCode.TASK_EXECUTE_FAILED,
                    "导出文件写入失败：" + e.getMessage(), e);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("fileName", file.getFileName().toString());
        r.put("relativePath", relativeOf(file));
        r.put("fileSize", sizeOf(file));
        r.put("featureCount", items.size());
        r.put("format", fmt);
        log.info("检索结果导出：{} 条，格式 {}，路径 {}", items.size(), fmt, r.get("relativePath"));
        return r;
    }

    /**
     * 结果转图层（API-709）。
     *
     * <p>把检索命中的要素复制成一个新的物理图层，并登记到 gis_layer。
     * 这是"检索 → 沉淀为图层"的闭环，用于把临时分析结果保存下来。</p>
     *
     * @param queryType  查询类型
     * @param query      查询条件
     * @param layerName  新图层名称
     * @param layerCode  新图层编码
     * @param createBy   创建人
     * @return 新图层信息
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> toLayer(String queryType, Map<String, Object> query,
                                       String layerName, String layerCode, String createBy) {
        if (layerName == null || layerName.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "layerName 不能为空");
        }
        if (layerCode == null || layerCode.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "layerCode 不能为空");
        }
        // 编码唯一性检查
        List<Map<String, Object>> exists = searchService.query(
                "select layer_id from gis_layer where layer_code = ? and del_flag = '0'",
                List.of(layerCode));
        if (!exists.isEmpty()) {
            throw new GisBizException(GisErrorCode.LAYER_DUPLICATE,
                    "图层编码已存在：" + layerCode);
        }

        Map<String, Object> hit = reExecute(queryType, query);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) hit.getOrDefault("items", List.of());
        if (items.isEmpty()) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "检索结果为空，无法转图层");
        }

        String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String table = "lyr_search_" + layerCode.replaceAll("[^a-z0-9_]", "_") + "_" + date;

        try (java.sql.Connection conn = openSlave();
             java.sql.Statement st = conn.createStatement()) {
            // 建表：结构对齐现有要素表（feature_uuid/geom/props/version/del_flag）
            st.execute("create table if not exists " + table + " ("
                    + "fid bigserial primary key, "
                    + "feature_uuid uuid not null, "
                    + "geom geometry(GEOMETRY, 4490), "
                    + "props jsonb, "
                    + "version int not null default 1, "
                    + "del_flag char(1) not null default '0', "
                    + "create_time timestamp default now(), "
                    + "update_time timestamp)");
            // 插入要素（几何用 WKT，属性用 jsonb）
            int inserted = 0;
            try (java.sql.PreparedStatement ps = conn.prepareStatement(
                    "insert into " + table
                            + " (feature_uuid, geom, props, version, del_flag) values "
                            + "(cast(? as uuid), ST_GeomFromText(?, 4490), cast(? as jsonb), 1, '0')")) {
                for (Map<String, Object> it : items) {
                    String wkt = it.get("wkt") == null ? null : String.valueOf(it.get("wkt"));
                    if (wkt == null || wkt.isBlank()) {
                        continue;
                    }
                    ps.setString(1, UUID.randomUUID().toString());
                    ps.setString(2, wkt);
                    ps.setObject(3, it.get("props") == null ? "{}" : String.valueOf(it.get("props")),
                            java.sql.Types.OTHER);
                    ps.addBatch();
                    inserted++;
                }
                ps.executeBatch();
            }
            // 登记图层
            try (java.sql.PreparedStatement ps = conn.prepareStatement(
                    "insert into gis_layer (catalog_id, layer_name, layer_code, table_name, "
                            + "layer_type, geometry_type, srid, feature_count, status, create_by, create_time) "
                            + "values (?, ?, ?, ?, 'VECTOR', 'GEOMETRY', 4490, ?, '0', ?, now()) "
                            + "returning layer_id")) {
                ps.setLong(1, 1L);
                ps.setString(2, layerName);
                ps.setString(3, layerCode);
                ps.setString(4, table);
                ps.setInt(5, inserted);
                ps.setString(6, createBy);
                try (java.sql.ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    Map<String, Object> r = new LinkedHashMap<>();
                    r.put("layerId", rs.getLong(1));
                    r.put("layerName", layerName);
                    r.put("layerCode", layerCode);
                    r.put("tableName", table);
                    r.put("featureCount", inserted);
                    log.info("检索结果转图层：{} 条 -> 表 {}", inserted, table);
                    return r;
                }
            }
        } catch (java.sql.SQLException e) {
            throw new GisBizException(GisErrorCode.TASK_EXECUTE_FAILED,
                    "转图层失败：" + searchService.rootMessage(e));
        }
    }

    /**
     * 按原条件重新执行检索。
     *
     * @param queryType 类型
     * @param query     条件
     * @return 检索结果
     */
    private Map<String, Object> reExecute(String queryType, Map<String, Object> query) {
        Map<String, Object> q = query == null ? Map.of() : query;
        switch (queryType.toLowerCase(java.util.Locale.ROOT)) {
            case "within":
                return spatialSearchService.searchWithin(
                        str(q.get("wkt")), str(q.get("relation")), longList(q.get("layerIds")));
            case "buffer":
                return spatialSearchService.searchBuffer(
                        str(q.get("core")), dbl(q.get("radius")), longList(q.get("layerIds")));
            case "business":
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> conds = q.get("conditions") instanceof List
                        ? (List<Map<String, Object>>) q.get("conditions") : List.of();
                return spatialSearchService.searchBusiness(
                        str(q.get("theme")), conds, longList(q.get("layerIds")));
            case "place":
                return searchService.searchPlace(str(q.get("keyword")), str(q.get("type")), str(q.get("adcode")));
            default:
                throw new GisBizException(GisErrorCode.ENUM_INVALID,
                        "不支持的 queryType：" + queryType + "（支持 within/buffer/business/place）");
        }
    }

    /**
     * 写 CSV。
     *
     * @param file  文件
     * @param items 结果
     * @throws IOException 失败
     */
    private void writeCsv(Path file, List<Map<String, Object>> items) throws IOException {
        try (Writer w = new OutputStreamWriter(Files.newOutputStream(file), StandardCharsets.UTF_8)) {
            // UTF-8 BOM：Excel 打开中文不乱码的唯一稳妥方式
            w.write('\uFEFF');
            w.write("layer_id,layer_code,feature_uuid,wkt,props\r\n");
            for (Map<String, Object> it : items) {
                w.write(csv(it.get("layerId")));
                w.write(",");
                w.write(csv(it.get("layerCode")));
                w.write(",");
                w.write(csv(it.get("feature_uuid")));
                w.write(",");
                w.write(csv(it.get("wkt")));
                w.write(",");
                w.write(csv(it.get("props")));
                w.write("\r\n");
            }
        }
    }

    /**
     * 写 GeoJSON。
     *
     * @param file  文件
     * @param items 结果
     * @throws IOException 失败
     */
    private void writeGeoJson(Path file, List<Map<String, Object>> items) throws IOException {
        try (Writer w = new OutputStreamWriter(Files.newOutputStream(file), StandardCharsets.UTF_8)) {
            w.write("{\"type\":\"FeatureCollection\",\"crs\":{\"type\":\"name\","
                    + "\"properties\":{\"name\":\"urn:ogc:def:crs:EPSG::4490\"}},\"features\":[");
            boolean first = true;
            for (Map<String, Object> it : items) {
                String wkt = it.get("wkt") == null ? null : String.valueOf(it.get("wkt"));
                if (wkt == null) continue;
                String geojsonGeom;
                try {
                    geojsonGeom = new org.geotools.geojson.geom.GeometryJSON()
                            .toString(new org.locationtech.jts.io.WKTReader().read(wkt));
                } catch (Exception e) {
                    continue;
                }
                if (!first) w.write(",");
                first = false;
                w.write("{\"type\":\"Feature\",\"id\":\"");
                w.write(String.valueOf(it.get("feature_uuid")));
                w.write("\",\"geometry\":");
                w.write(geojsonGeom);
                w.write(",\"properties\":");
                Object props = it.get("props");
                w.write(props == null || String.valueOf(props).isBlank() ? "{}" : String.valueOf(props));
                w.write("}");
            }
            w.write("]}");
        }
    }

    /**
     * 生成导出文件路径。
     *
     * @param fmt 格式
     * @return 路径
     * @throws IOException 失败
     */
    private Path newExportFile(String fmt) throws IOException {
        String ext = "CSV".equals(fmt) ? "csv" : "geojson";
        Path dir = Path.of(dataRoot, "exports",
                LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy/MM")));
        Files.createDirectories(dir);
        return dir.resolve("search_" + System.currentTimeMillis() + "_"
                + UUID.randomUUID().toString().substring(0, 6) + "." + ext);
    }

    /**
     * 相对路径（不暴露绝对路径，§9.4）。
     *
     * @param file 文件
     * @return 相对路径
     */
    private String relativeOf(Path file) {
        Path root = Path.of(dataRoot).toAbsolutePath().normalize();
        Path abs = file.toAbsolutePath().normalize();
        return abs.startsWith(root) ? root.relativize(abs).toString().replace('\\', '/')
                : file.getFileName().toString();
    }

    /**
     * 取文件大小。
     *
     * @param file 文件
     * @return 字节数
     */
    private long sizeOf(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return 0;
        }
    }

    /**
     * CSV 转义（RFC 4180）。
     *
     * @param v 值
     * @return 转义后
     */
    private String csv(Object v) {
        if (v == null) return "";
        String s = String.valueOf(v);
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            return '"' + s.replace("\"", "\"\"") + '"';
        }
        return s;
    }

    /**
     * 字符串取值。
     *
     * @param v 值
     * @return 字符串或 null
     */
    private String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    /**
     * 取 Double。
     *
     * @param v 值
     * @return 数值或 null
     */
    private Double dbl(Object v) {
        if (v == null) return null;
        try {
            return Double.parseDouble(String.valueOf(v));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 取 Long 列表。
     *
     * @param v 值
     * @return 列表
     */
    private List<Long> longList(Object v) {
        if (!(v instanceof List<?> list)) return List.of();
        List<Long> out = new ArrayList<>();
        for (Object o : list) {
            try {
                out.add(Long.parseLong(String.valueOf(o)));
            } catch (NumberFormatException ignored) {
                // 跳过非法值
            }
        }
        return out;
    }

    /**
     * 打开 PostgreSQL 连接。
     *
     * @return 连接
     * @throws java.sql.SQLException 失败
     */
    private java.sql.Connection openSlave() throws java.sql.SQLException {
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
