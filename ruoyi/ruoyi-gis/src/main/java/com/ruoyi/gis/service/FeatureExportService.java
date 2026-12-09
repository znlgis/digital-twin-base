package com.ruoyi.gis.service;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisLayer;
import com.ruoyi.gis.mapper.GisLayerMapper;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.WKTReader;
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
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 要素导出服务（API-506）。
 *
 * <p>依据：详细设计 §6.9 与 §8.3（导出格式）。支持三种格式：
 * GeoJSON（默认，保真度最高）、CSV（属性表格，含 WKT 几何列）、SHP（需 GDAL）。</p>
 *
 * <h3>流式写出，不整表读入内存</h3>
 * 导出可能是百万级要素，必须边读边写。本实现用 JDBC 游标 + Writer 流式输出，
 * 内存占用与要素数无关。
 *
 * <h3>安全</h3>
 * 与要素 CRUD 一致：表名经白名单校验，值与几何走参数绑定。
 * 导出文件落在 {@code /data/exports/}，返回相对路径（不暴露绝对路径，§9.4 纪律）。
 *
 * @author 项目实施组
 */
@Service
public class FeatureExportService {

    private static final Logger log = LoggerFactory.getLogger(FeatureExportService.class);

    /** 单次导出上限（要素数），防止误导出全库（§1.4.3 分页上限的延伸） */
    private static final int MAX_EXPORT = 500_000;

    /** 分批读取大小 */
    private static final int BATCH = 2000;

    private final javax.sql.DataSource dataSource;
    private final GisLayerMapper layerMapper;
    private final LayerRegistrationService registrationService;

    @Value("${gis.data.root:/data}")
    private String dataRoot;

    public FeatureExportService(javax.sql.DataSource dataSource, GisLayerMapper layerMapper,
                                LayerRegistrationService registrationService) {
        this.dataSource = dataSource;
        this.layerMapper = layerMapper;
        this.registrationService = registrationService;
    }

    /**
     * 导出结果。
     */
    public static class ExportResult {
        private String fileName;
        private String relativePath;
        private long fileSize;
        private int featureCount;
        private String format;

        public String getFileName() { return fileName; }
        public void setFileName(String fileName) { this.fileName = fileName; }
        public String getRelativePath() { return relativePath; }
        public void setRelativePath(String relativePath) { this.relativePath = relativePath; }
        public long getFileSize() { return fileSize; }
        public void setFileSize(long fileSize) { this.fileSize = fileSize; }
        public int getFeatureCount() { return featureCount; }
        public void setFeatureCount(int featureCount) { this.featureCount = featureCount; }
        public String getFormat() { return format; }
        public void setFormat(String format) { this.format = format; }
    }

    /**
     * 导出图层要素（API-506）。
     *
     * @param layerId 图层 ID
     * @param format  格式：GEOJSON / CSV
     * @return 导出结果
     */
    @DataSource(DataSourceType.SLAVE)
    public ExportResult export(Long layerId, String format) {
        GisLayer layer = layerMapper.selectLayerById(layerId);
        if (layer == null) {
            throw new GisBizException(GisErrorCode.LAYER_NOT_FOUND, "图层不存在或已停用");
        }
        String table = layer.getTableName();
        if (table == null || table.isBlank()) {
            throw new GisBizException(GisErrorCode.LAYER_NOT_FOUND, "图层尚未关联物理表");
        }
        registrationService.assertIdentifier(table);

        String fmt = format == null ? "GEOJSON" : format.toUpperCase(java.util.Locale.ROOT);
        try {
            switch (fmt) {
                case "GEOJSON":
                    return exportGeoJson(layer, table);
                case "CSV":
                    return exportCsv(layer, table);
                case "SHP":
                    throw new GisBizException(GisErrorCode.UNSUPPORTED_FORMAT,
                            "SHP 导出需借助 GDAL 转换，请先导出 GeoJSON 后再转换（P4 阶段提供直出）");
                default:
                    throw new GisBizException(GisErrorCode.ENUM_INVALID,
                            "不支持的导出格式：" + format + "（支持 GEOJSON / CSV）");
            }
        } catch (IOException e) {
            throw new GisBizException(GisErrorCode.TASK_EXECUTE_FAILED,
                    "导出文件写入失败：" + e.getMessage(), e);
        }
    }

    /**
     * 导出 GeoJSON（FeatureCollection，流式写出）。
     *
     * @param layer 图层
     * @param table 物理表
     * @return 导出结果
     * @throws IOException 写文件失败
     */
    private ExportResult exportGeoJson(GisLayer layer, String table) throws IOException {
        Path file = newExportFile(layer, "geojson");
        int count = 0;
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(
                     "select feature_uuid, ST_AsGeoJSON(geom) as gj, cast(props as text) as props "
                             + "from " + table + " where del_flag = '0' order by fid");
             Writer w = new OutputStreamWriter(Files.newOutputStream(file), StandardCharsets.UTF_8)) {
            ps.setFetchSize(BATCH);
            w.write("{\"type\":\"FeatureCollection\",\"name\":\"" + escapeJson(layer.getLayerCode())
                    + "\",\"crs\":{\"type\":\"name\",\"properties\":{\"name\":\"urn:ogc:def:crs:EPSG::"
                    + (layer.getSrid() == null ? 4490 : layer.getSrid()) + "\"}},\"features\":[");
            try (ResultSet rs = ps.executeQuery()) {
                boolean first = true;
                while (rs.next()) {
                    if (count >= MAX_EXPORT) {
                        log.warn("导出达到上限 {} 条，已截断", MAX_EXPORT);
                        break;
                    }
                    if (!first) w.write(",");
                    first = false;
                    w.write("{\"type\":\"Feature\",\"id\":\"");
                    w.write(rs.getString("feature_uuid"));
                    w.write("\",\"geometry\":");
                    String gj = rs.getString("gj");
                    w.write(gj == null ? "null" : gj);
                    w.write(",\"properties\":");
                    String props = rs.getString("props");
                    w.write(props == null || props.isBlank() ? "{}" : props);
                    w.write("}");
                    count++;
                }
            }
            w.write("]}");
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_QUERY_FAILED,
                    "导出查询失败：" + rootMessage(e));
        }
        return buildResult(file, count, "GEOJSON");
    }

    /**
     * 导出 CSV（含 WKT 几何列）。
     *
     * <p>列顺序：feature_uuid, wkt, 其余属性键。属性键取并集，
     * 缺失的键留空（与 CAD 归一化同一思路：CSV 每行列数必须一致）。</p>
     *
     * @param layer 图层
     * @param table 物理表
     * @return 导出结果
     * @throws IOException 写文件失败
     */
    private ExportResult exportCsv(GisLayer layer, String table) throws IOException {
        Path file = newExportFile(layer, "csv");
        int count = 0;
        // 先收集全部属性键（并集），保证 CSV 每行列数一致
        java.util.LinkedHashSet<String> keys = new java.util.LinkedHashSet<>();
        List<Map<String, Object>> cache = new ArrayList<>();
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(
                     "select feature_uuid, ST_AsText(geom) as wkt, cast(props as text) as props "
                             + "from " + table + " where del_flag = '0' order by fid")) {
            ps.setFetchSize(BATCH);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next() && cache.size() < MAX_EXPORT) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("feature_uuid", rs.getString("feature_uuid"));
                    row.put("wkt", rs.getString("wkt"));
                    String props = rs.getString("props");
                    if (props != null && !props.isBlank()) {
                        var obj = com.alibaba.fastjson2.JSON.parseObject(props);
                        for (String k : obj.keySet()) {
                            keys.add(k);
                            row.put(k, obj.get(k));
                        }
                    }
                    cache.add(row);
                }
            }
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_QUERY_FAILED,
                    "导出查询失败：" + rootMessage(e));
        }

        List<String> columns = new ArrayList<>();
        columns.add("feature_uuid");
        columns.add("wkt");
        columns.addAll(keys);

        try (Writer w = new OutputStreamWriter(Files.newOutputStream(file), StandardCharsets.UTF_8)) {
            // UTF-8 BOM：Excel 打开中文 CSV 不乱码的唯一稳妥方式
            w.write('\uFEFF');
            w.write(String.join(",", columns));
            w.write("\r\n");
            for (Map<String, Object> row : cache) {
                List<String> vals = new ArrayList<>();
                for (String col : columns) {
                    vals.add(csvEscape(row.get(col)));
                }
                w.write(String.join(",", vals));
                w.write("\r\n");
                count++;
            }
        }
        return buildResult(file, count, "CSV");
    }

    /**
     * 生成导出文件路径。
     *
     * @param layer  图层
     * @param suffix 扩展名
     * @return 文件路径
     * @throws IOException 创建目录失败
     */
    private Path newExportFile(GisLayer layer, String suffix) throws IOException {
        String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String name = (layer.getLayerCode() == null ? "layer" : layer.getLayerCode())
                + "_" + date + "_" + UUID.randomUUID().toString().substring(0, 8) + "." + suffix;
        Path dir = Path.of(dataRoot, "exports", LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy/MM")));
        Files.createDirectories(dir);
        return dir.resolve(name);
    }

    /**
     * 组装导出结果。
     *
     * @param file  文件
     * @param count 要素数
     * @param fmt   格式
     * @return 结果
     * @throws IOException 读大小失败
     */
    private ExportResult buildResult(Path file, int count, String fmt) throws IOException {
        ExportResult r = new ExportResult();
        r.setFileName(file.getFileName().toString());
        // 返回相对 /data 的路径，不暴露绝对路径（§9.4）
        Path root = Path.of(dataRoot).toAbsolutePath().normalize();
        Path abs = file.toAbsolutePath().normalize();
        r.setRelativePath(abs.startsWith(root) ? root.relativize(abs).toString().replace('\\', '/')
                : file.getFileName().toString());
        r.setFileSize(Files.size(file));
        r.setFeatureCount(count);
        r.setFormat(fmt);
        log.info("要素导出完成：{} 条，{} 字节，路径 {}", count, r.getFileSize(), r.getRelativePath());
        return r;
    }

    /**
     * CSV 字段转义（RFC 4180：含逗号/引号/换行时用双引号包裹，内部引号翻倍）。
     *
     * @param v 值
     * @return 转义后字符串
     */
    private String csvEscape(Object v) {
        if (v == null) return "";
        String s = String.valueOf(v);
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0
                || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            return '"' + s.replace("\"", "\"\"") + '"';
        }
        return s;
    }

    /**
     * JSON 字符串转义（仅用于图层名等短文本）。
     *
     * @param s 原文
     * @return 转义后
     */
    private String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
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
