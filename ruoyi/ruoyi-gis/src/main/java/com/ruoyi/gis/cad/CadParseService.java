package com.ruoyi.gis.cad;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.spatial.SpatialIoService;
import com.ruoyi.gis.spatial.model.Envelope;
import com.ruoyi.gis.spatial.model.FieldDef;
import com.ruoyi.gis.spatial.model.GeometryType;
import com.ruoyi.gis.spatial.model.ReadRequest;
import com.ruoyi.gis.spatial.model.SpatialFeature;
import com.ruoyi.gis.spatial.model.SpatialLayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * CAD 解析服务（API-303）。
 *
 * <p>依据：详细设计 §8.4。CAD 上图的难点不在解析而在配准，但解析仍需解决一个
 * 前置问题：<b>OGU4J 不支持 DXF/DWG</b>（只支持 SHP/GeoJSON/FileGDB/PostGIS 等）。</p>
 *
 * <h3>解析路线</h3>
 * <pre>
 *   DXF ──(CadDxfPreprocessor 注入代码页)──> GDAL ogr2ogr ──> GeoJSON
 *                                                              │
 *                              OGU4J GeoJSON 通道（复用 SpatialIoService）←┘
 * </pre>
 * 这样 CAD 与 SHP 共用同一套读取、编码、入库链路，只需在入口做一次格式转换。
 * <b>DWG 不支持</b>：GDAL 的 CAD 驱动对 DWG 只有只读栅格/有限矢量能力，
 * 且依赖商业库，方案 §3.3 已明确"DWG 支持基础实体解析"，实际能力受 GDAL 编译选项限制；
 * 本实现返回明确错误提示用户另存为 DXF，<b>不静默降级</b>。
 *
 * <h3>解析内容（对应 API-303 出参）</h3>
 * 图层列表（DXF 的 Layer 属性）、实体类型统计、范围、是否含坐标、字段。
 *
 * @author 项目实施组
 */
@Service
public class CadParseService {

    private static final Logger log = LoggerFactory.getLogger(CadParseService.class);

    /** DXF 中表示图层名的属性键（GDAL DXF 驱动的输出字段） */
    public static final String FIELD_LAYER = "Layer";

    /**
     * 转换时使用的占位坐标系（CGCS2000 地理坐标）。
     *
     * <p><b>为什么必须给 SRS</b>：DXF 本身不含坐标系信息，GDAL 转出的 GeoJSON 因而没有
     * {@code crs} 字段；而 OGU4J 的 GeoJSON 解析要求有坐标系，否则抛"不支持的坐标系"。</p>
     *
     * <p><b>这只是让解析通过的占位值，不代表图纸真实坐标系</b>。
     * CAD 图纸通常是图纸坐标（毫米/米），真实地理坐标由 {@code CadImportHandler}
     * 的配准步骤（方式 A/B/C）确定并覆盖。</p>
     */
    public static final String PLACEHOLDER_SRS = "EPSG:4490";

    /**
     * GeoJSON 输出参数。
     *
     * <p><b>不能加 {@code -lco RFC7946=YES}</b>：RFC 7946 规定 GeoJSON <b>不应携带 crs 成员</b>，
     * GDAL 会据此省略 {@code crs} 字段；而 OGU4J 的 GeoJSON 解析要求有坐标系，
     * 缺失时抛"不支持的坐标系"。实测两者不可兼得，故用 GDAL 默认（GJ2008 风格）输出，
     * 它保留 {@code crs: {urn:ogc:def:crs:EPSG::4490}}。</p>
     */
    private static final java.util.List<String> GEOJSON_ARGS =
            java.util.List.of("-a_srs", PLACEHOLDER_SRS);

    private final CadDxfPreprocessor preprocessor;
    private final GdalCliRunner gdal;
    private final SpatialIoService spatialIoService;

    public CadParseService(CadDxfPreprocessor preprocessor,
                           GdalCliRunner gdal,
                           SpatialIoService spatialIoService) {
        this.preprocessor = preprocessor;
        this.gdal = gdal;
        this.spatialIoService = spatialIoService;
    }

    /**
     * CAD 解析结果（对应 API-303 出参）。
     */
    public static class CadInspectResult {
        /** 图层列表（DXF Layer 值 + 实体数） */
        private Map<String, Integer> layers = new LinkedHashMap<>();
        /** 实体类型统计（LineString / Point / Polygon …） */
        private Map<String, Integer> geometryTypes = new TreeMap<>();
        /** 要素总数 */
        private int featureCount;
        /** 图纸范围（图纸坐标系，非地理坐标） */
        private Envelope bbox;
        /** 是否含有效坐标 */
        private boolean hasCoordinate;
        /** 字段列表 */
        private List<String> fields = new ArrayList<>();
        /** 检测到的编码 */
        private String encoding;
        /** DXF 声明的代码页 */
        private String declaredCodepage;
        /** 是否因缺少代码页而改写了副本 */
        private boolean codepageInjected;

        public Map<String, Integer> getLayers() {
            return layers;
        }

        public Map<String, Integer> getGeometryTypes() {
            return geometryTypes;
        }

        public int getFeatureCount() {
            return featureCount;
        }

        public Envelope getBbox() {
            return bbox;
        }

        public boolean isHasCoordinate() {
            return hasCoordinate;
        }

        public List<String> getFields() {
            return fields;
        }

        public String getEncoding() {
            return encoding;
        }

        public String getDeclaredCodepage() {
            return declaredCodepage;
        }

        public boolean isCodepageInjected() {
            return codepageInjected;
        }

        public void setFeatureCount(int featureCount) {
            this.featureCount = featureCount;
        }

        public void setBbox(Envelope bbox) {
            this.bbox = bbox;
        }

        public void setHasCoordinate(boolean hasCoordinate) {
            this.hasCoordinate = hasCoordinate;
        }

        public void setFields(List<String> fields) {
            this.fields = fields;
        }

        public void setEncoding(String encoding) {
            this.encoding = encoding;
        }

        public void setDeclaredCodepage(String declaredCodepage) {
            this.declaredCodepage = declaredCodepage;
        }

        public void setCodepageInjected(boolean codepageInjected) {
            this.codepageInjected = codepageInjected;
        }
    }

    /**
     * 解析 CAD 图纸元信息（同步，目标 < 10 秒）。
     *
     * @param dxfPath DXF 路径
     * @return 解析结果
     */
    public CadInspectResult inspect(Path dxfPath) {
        if (dxfPath == null || !Files.exists(dxfPath)) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "CAD 文件不存在：" + dxfPath);
        }
        String name = dxfPath.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        if (name.endsWith(".dwg")) {
            throw new GisBizException(GisErrorCode.UNSUPPORTED_FORMAT,
                    "暂不支持 DWG 直接解析（GDAL 对 DWG 的矢量支持依赖商业库）。"
                            + "请在 CAD 软件中另存为 DXF 后重新上传");
        }
        if (!name.endsWith(".dxf")) {
            throw new GisBizException(GisErrorCode.UNSUPPORTED_FORMAT,
                    "仅支持 DXF 格式，当前文件：" + dxfPath.getFileName());
        }

        CadInspectResult result = new CadInspectResult();
        Path geoJson = null;
        try (CadDxfPreprocessor.Prepared prepared = preprocessor.prepare(dxfPath)) {
            result.setEncoding(prepared.getEncoding().name());
            result.setDeclaredCodepage(prepared.getDeclaredCodepage());
            result.setCodepageInjected(prepared.isRewritten());

            // DXF → GeoJSON（GDAL 转换是唯一能处理 DXF 的方式）
            // 注意：必须先删掉 createTempFile 生成的占位文件——
            // GDAL 的 GeoJSON 驱动拒绝覆盖已存在的文件（ERROR 6:
            // "The GeoJSON driver does not overwrite existing files"）
            geoJson = newTempGeoJsonPath();
            gdal.ogr2ogr(prepared.getPath(), geoJson, "GeoJSON",
                    List.of("-a_srs", PLACEHOLDER_SRS));
            normalizeGeoJsonProperties(geoJson);

            SpatialLayer layer = spatialIoService.read(ReadRequest.ofFile(geoJson.toString()));
            fill(result, layer);
            return result;
        } catch (com.ruoyi.gis.spatial.SpatialException e) {
            throw new GisBizException(e.getErrorCode(),
                    "CAD 转换后的数据解析失败：" + e.getMessage(), e);
        } catch (IOException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_PARSE_FAILED,
                    "CAD 解析失败：" + e.getMessage(), e);
        } finally {
            if (geoJson != null) {
                try {
                    Files.deleteIfExists(geoJson);
                } catch (IOException ignored) {
                    // 清理失败不影响主流程
                }
            }
        }
    }

    /**
     * 统一 GeoJSON 中各 feature 的属性键集。
     *
     * <h3>为什么必须做</h3>
     * GDAL 把 DXF 转 GeoJSON 时<b>只输出该 feature 实际有的属性</b>：
     * TEXT 实体有 {@code Text}，LINE/CIRCLE 没有。而 OGU4J 的 GeoJSON 解析器
     * 按<b>首个要素的 schema</b> 建立字段列表，遇到后续要素缺少该字段时抛
     * {@code IllegalArgumentException: No such attribute:Text}，整个解析失败。
     *
     * <h3>做法</h3>
     * 取所有 feature 属性键的并集，对每个 feature 补齐缺失键（值为空字符串）。
     *
     * <p><b>为什么用空字符串而不是 null</b>：fastjson2 默认不序列化 null 值，
     * 补 null 会在 {@code toJSONString()} 时被丢弃，归一化等于没做。</p>
     * 这样既保住全部属性（不用 {@code -select} 丢弃字段），又满足 OGU4J 的等结构要求。
     *
     * @param geoJson GeoJSON 文件（就地改写）
     */
    void normalizeGeoJsonProperties(Path geoJson) {
        try {
            String text = Files.readString(geoJson, StandardCharsets.UTF_8);
            com.alibaba.fastjson2.JSONObject root = com.alibaba.fastjson2.JSON.parseObject(text);
            com.alibaba.fastjson2.JSONArray features = root.getJSONArray("features");
            if (features == null || features.isEmpty()) {
                return;
            }
            java.util.LinkedHashSet<String> allKeys = new java.util.LinkedHashSet<>();
            for (int i = 0; i < features.size(); i++) {
                com.alibaba.fastjson2.JSONObject f = features.getJSONObject(i);
                com.alibaba.fastjson2.JSONObject props = f.getJSONObject("properties");
                if (props != null) {
                    allKeys.addAll(props.keySet());
                }
            }
            if (allKeys.isEmpty()) {
                return;
            }
            boolean changed = false;
            for (int i = 0; i < features.size(); i++) {
                com.alibaba.fastjson2.JSONObject f = features.getJSONObject(i);
                com.alibaba.fastjson2.JSONObject props = f.getJSONObject("properties");
                if (props == null) {
                    props = new com.alibaba.fastjson2.JSONObject();
                    f.put("properties", props);
                    changed = true;
                }
                for (String key : allKeys) {
                    if (!props.containsKey(key)) {
                        // 用空字符串而非 null：fastjson2 默认<b>不序列化 null 值</b>，
                        // 补 null 会在写出时被丢弃，归一化等于没做（实测踩过）。
                        props.put(key, "");
                        changed = true;
                    }
                }
            }
            if (changed) {
                Files.writeString(geoJson, root.toJSONString(), StandardCharsets.UTF_8);
                log.debug("GeoJSON 属性已归一：{} 个键", allKeys.size());
            }
        } catch (Exception e) {
            log.warn("GeoJSON 属性归一失败（继续尝试解析）：{}", e.getMessage());
        }
    }

    /**
     * 生成一个"尚不存在"的临时 GeoJSON 路径。
     *
     * <p>{@code Files.createTempFile} 会<b>先创建空文件</b>，而 GDAL 的 GeoJSON 驱动
     * 在目标已存在时直接报错（{@code ERROR 6: The GeoJSON driver does not overwrite
     * existing files}）。因此这里生成唯一路径后立即删除占位文件，交给 GDAL 创建。</p>
     *
     * @return 不存在的临时文件路径
     * @throws IOException 生成失败
     */
    private Path newTempGeoJsonPath() throws IOException {
        Path p = Files.createTempFile("cad-", ".geojson");
        Files.deleteIfExists(p);
        return p;
    }

    /**
     * 把解析结果填入统计结构。
     *
     * @param result 结果对象
     * @param layer  图层
     */
    private void fill(CadInspectResult result, SpatialLayer layer) {
        result.setFeatureCount(layer.size());
        result.setBbox(layer.getBbox());
        result.setHasCoordinate(layer.getBbox() != null && !layer.getBbox().isEmpty());

        List<String> fields = new ArrayList<>();
        for (FieldDef f : layer.getFields()) {
            fields.add(f.getName());
        }
        result.setFields(fields);

        // 按 DXF Layer 属性聚合
        for (SpatialFeature feature : layer.getFeatures()) {
            Object layerName = feature.getProperties().get(FIELD_LAYER);
            String key = layerName == null ? "(默认图层)" : String.valueOf(layerName);
            result.layers.merge(key, 1, Integer::sum);

            var geom = feature.getGeometry();
            String type = geom == null ? "NULL" : geom.getGeometryType();
            result.geometryTypes.merge(type, 1, Integer::sum);
        }
        log.info("CAD 解析完成：{} 个要素，{} 个图层，范围={}",
                result.getFeatureCount(), result.layers.size(), result.getBbox());
    }

    /**
     * 转换 DXF 为 GeoJSON 并返回临时文件路径（供导入任务复用）。
     *
     * @param dxfPath DXF 路径
     * @return GeoJSON 临时文件（调用方负责删除）
     */
    public Path toGeoJson(Path dxfPath) {
        CadDxfPreprocessor.Prepared prepared = preprocessor.prepare(dxfPath);
        try {
            Path geoJson = newTempGeoJsonPath();
            gdal.ogr2ogr(prepared.getPath(), geoJson, "GeoJSON",
                    List.of("-a_srs", PLACEHOLDER_SRS));
            normalizeGeoJsonProperties(geoJson);
            return geoJson;
        } catch (IOException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_PARSE_FAILED,
                    "CAD 转换失败：" + e.getMessage(), e);
        } finally {
            prepared.close();
        }
    }
}
