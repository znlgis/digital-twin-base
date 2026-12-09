package com.ruoyi.gis.spatial.impl;

import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.spatial.FormatDetector;
import com.ruoyi.gis.spatial.SpatialException;
import com.ruoyi.gis.spatial.SpatialIoService;
import com.ruoyi.gis.spatial.model.FormatType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.ruoyi.gis.spatial.model.ReadRequest;
import com.ruoyi.gis.spatial.model.SpatialLayer;
import com.ruoyi.gis.spatial.model.ValidationResult;
import com.ruoyi.gis.spatial.model.WriteRequest;
import com.znlgis.ogu4j.datasource.OguLayerUtil;
import com.znlgis.ogu4j.engine.enums.DataFormatType;
import com.znlgis.ogu4j.engine.enums.GisEngineType;
import com.znlgis.ogu4j.engine.model.layer.OguLayer;
import org.springframework.stereotype.Service;

/**
 * 空间管道适配层实现 —— <b>全工程唯一允许 import com.znlgis.ogu4j 的位置</b>。
 *
 * <p>本类由 ArchUnit 规则守护（见 ArchitectureTest.ogu4j_only_in_spatial），
 * 其他包出现 OGU4J 依赖会导致 CI 失败。</p>
 *
 * <p>实现状态（P0）：读路径已打通 SHP / GeoJSON（GeoTools 引擎，纯 Java）；
 * 写路径、坐标转换、几何校验在 P1 阶段按 WBS-P101 / P103 / P104 补全。
 * 适配层四方法签名在整个项目周期内不变，只换实现。</p>
 *
 * <p>替换策略：若上游停止维护，新写 GeoToolsSpatialIoServiceImpl 实现同一接口即可，
 * 业务层零改动。</p>
 *
 * @author 项目实施组
 */
@Service
public class OguSpatialIoServiceImpl implements SpatialIoService {

    private static final Logger log = LoggerFactory.getLogger(OguSpatialIoServiceImpl.class);

    /**
     * .prj 缺失时使用的占位 WKT（CGCS2000 地理坐标）。
     *
     * <p><b>仅用于让 OGU4J 的必需文件校验通过</b>，不代表数据真实坐标系。
     * 真实坐标系必须由 {@code CrsInferenceService} 依据坐标范围与命名线索判定；
     * 若判定不出，任务失败并要求用户确认（§4.5【坐标纪律】）。</p>
     */
    private static final String CGCS2000_PLACEHOLDER_PRJ = "GEOGCS[\"GCS_China_Geodetic_Coordinate_System_2000\","
            + "DATUM[\"D_China_2000\",SPHEROID[\"CGCS2000\",6378137.0,298.257222101]],"
            + "PRIMEM[\"Greenwich\",0.0],UNIT[\"Degree\",0.0174532925199433]]";

    /**
     * 定位 .prj 文件（大小写不敏感）。
     *
     * @param shpPath SHP 路径
     * @return .prj 路径；不存在返回 null
     */
    private java.nio.file.Path resolvePrj(java.nio.file.Path shpPath) {
        String base = shpPath.toString();
        int dot = base.lastIndexOf('.');
        String stem = dot > 0 ? base.substring(0, dot) : base;
        for (String ext : new String[]{".prj", ".PRJ"}) {
            java.nio.file.Path p = java.nio.file.Path.of(stem + ext);
            if (java.nio.file.Files.exists(p)) {
                return p;
            }
        }
        return null;
    }

    /**
     * 判断 OGU4J 能否处理该 .prj 声明的坐标系。
     *
     * <p><b>上游库限制</b>（实测）：{@code GeoToolsLayerReader.fromSimpleFeatureCollection()}
     * 对 schema 的 CRS 调用 {@code CrsUtil.standardizeCRS(crs)}，该方法只接受与
     * 内部列表（EPSG 3857 / 4490-4554）<b>完全匹配</b>的 CRS 对象。</p>
     *
     * <p>而 {@code ogr2ogr} 等工具写出的 .prj 常是 <b>Esri 风格 WKT</b>
     * （如 Web Mercator Auxiliary Sphere，无 AUTHORITY 段），解析出的 CRS 与内部
     * EPSG:3857 定义参数不完全一致，即使 {@code CRS.lookupEpsgCode} 能识别为 3857，
     * {@code standardizeCRS} 仍抛"不支持的坐标系"。</p>
     *
     * <p>处置：这种情况同样注入占位 .prj，让 OGU4J 只负责<b>读出几何与属性</b>；
     * 真实坐标系由 CrsInferenceService 从<b>原始 .prj</b> 判定（它用
     * {@code CRS.lookupEpsgCode} 按参数匹配，不受该限制）。</p>
     *
     * @param prjPath .prj 路径
     * @return true 表示 OGU4J 可直接处理
     */
    private boolean ogu4jCanHandle(java.nio.file.Path prjPath) {
        try {
            String wkt = java.nio.file.Files.readString(prjPath);
            com.znlgis.ogu4j.engine.util.CrsUtil.standardizeCRS(wkt);
            return true;
        } catch (Exception e) {
            log.info(".prj 声明坐标系超出 OGU4J 支持范围（{}），将注入占位 prj 以完成读取；"
                    + "真实坐标系由推断服务从原始 .prj 判定", e.getMessage());
            return false;
        }
    }

    /** OGU4J 图层模型转换器 */
    private final OguLayerConverter converter;

    /** 坐标转换服务 */
    private final TransformService transformService;

    /** DBF 字符集检测器（处理 LDID 误标，DR-03） */
    private final com.ruoyi.gis.spatial.EncodingDetector encodingDetector;

    /** 编码注入器（检测结果与 OGU4J 自带逻辑不一致时用临时目录注入 .cpg） */
    private final com.ruoyi.gis.spatial.ShpEncodingStager encodingStager;

    public OguSpatialIoServiceImpl(OguLayerConverter converter,
                                   TransformService transformService,
                                   com.ruoyi.gis.spatial.EncodingDetector encodingDetector,
                                   com.ruoyi.gis.spatial.ShpEncodingStager encodingStager) {
        this.converter = converter;
        this.transformService = transformService;
        this.encodingDetector = encodingDetector;
        this.encodingStager = encodingStager;
    }

    @Override
    public SpatialLayer read(ReadRequest request) throws SpatialException {
        if (request == null || request.getPath() == null || request.getPath().isBlank()) {
            throw new SpatialException(GisErrorCode.PARAM_MISSING, "读取路径不能为空");
        }
        FormatType format = FormatDetector.detect(request.getPath());
        DataFormatType dataFormat = toDataFormat(format);

        // 引擎路由：默认 GeoToolsEngine（纯 Java）；FileGDB 等 GDAL 独占格式切 GdalEngine
        GisEngineType engine = format.isRequiresGdal() ? GisEngineType.GDAL : GisEngineType.GEOTOOLS;

        // SHP 编码处理（DR-03）：OGU4J 只认 .cpg 与 LDID=0x4D，其它情况一律回退 UTF-8，
        // 会把国内常见的 LDID=0x03/0x00 的 GBK 数据读成乱码。
        // 这里先检测；若检测结果与 OGU4J 自带逻辑不一致，则在临时目录注入 .cpg 后再读，
        // 源目录保持只读（详见 ShpEncodingStager 类注释）。
        com.ruoyi.gis.spatial.EncodingDetector.Detection detection = null;
        String readPath = request.getPath();
        com.ruoyi.gis.spatial.ShpEncodingStager.Staged staged = null;
        boolean explicitEncoding = request.getEncoding() != null && !request.getEncoding().isBlank();
        if (format == FormatType.SHP && !explicitEncoding) {
            detection = encodingDetector.detectByDbf(java.nio.file.Path.of(request.getPath()));
            if (detection.isWarned()) {
                log.warn("SHP 编码判定：{}", detection.getMessage());
            }
            // .prj 缺失时注入占位：OGU4J 把 .prj 列为必需文件，缺失会在读取阶段直接失败，
            // 导致设计 §4.5 的三级/四级坐标系推断策略永远没有机会执行。
            // 占位内容只用于让读取通过，真实坐标系由 CrsInferenceService 判定。
            java.nio.file.Path prjPath = resolvePrj(java.nio.file.Path.of(request.getPath()));
            String placeholderPrj = (prjPath == null || !ogu4jCanHandle(prjPath))
                    ? CGCS2000_PLACEHOLDER_PRJ : null;
            try {
                staged = encodingStager.stage(java.nio.file.Path.of(request.getPath()),
                        detection, placeholderPrj);
                readPath = staged.getShpPath().toString();
            } catch (java.io.IOException | RuntimeException ex) {
                log.warn("SHP 编码/占位注入失败，按原路径读取：{}", ex.getMessage());
                staged = null;
            }
        }

        try {
            // 注意：OGU4J 的 readLayer 第 4/5 参数为语义化过滤条件，
            // 不是表名与编码（源码 OguLayerUtil#readLayer 定义）：
            //   attributeFilter  —— 属性过滤表达式
            //   spatialFilterWkt —— 空间过滤 WKT
            // 底座对外只接受结构化条件（AttributeFilter），禁止自由 SQL 片段，
            // 因此属性过滤表达式在 P1 阶段由适配层安全拼装后传入；
            // 当前仅透传空间过滤，属性过滤留空。
            OguLayer oguLayer = OguLayerUtil.readLayer(
                    dataFormat,
                    readPath,
                    request.getLayerName(),
                    null,
                    request.getSpatialFilterWkt(),
                    engine);
            if (oguLayer == null) {
                throw new SpatialException(GisErrorCode.SPATIAL_PARSE_FAILED, "图层读取结果为空");
            }
            SpatialLayer layer = converter.toSpatialLayer(oguLayer);
            // 回填检测到的编码，供上层写 meta_json 与前端展示
            if (detection != null) {
                layer.setEncoding(detection.getCharset().name());
            }
            return layer;
        } catch (SpatialException e) {
            throw e;
        } catch (com.znlgis.ogu4j.exception.OguException e) {
            throw new SpatialException(GisErrorCode.SPATIAL_PARSE_FAILED, e.getMessage(), e);
        } catch (RuntimeException e) {
            String msg = e.getMessage() == null ? "" : e.getMessage();
            // .prj 缺失属坐标系信息缺失，按 2002 处理更符合错误码语义（DR-04）
            if (msg.contains(".prj") || msg.contains("缺少必要文件")) {
                throw new SpatialException(GisErrorCode.CRS_RECOGNIZE_FAILED,
                        "缺少坐标系文件（.prj），请手动指定坐标系后重试", e);
            }
            throw new SpatialException(GisErrorCode.SPATIAL_PARSE_FAILED, msg, e);
        } finally {
            if (staged != null) {
                staged.close();
            }
        }
    }

    @Override
    public void write(SpatialLayer layer, WriteRequest request) throws SpatialException {
        if (layer == null) {
            throw new SpatialException(GisErrorCode.PARAM_MISSING, "图层数据不能为空");
        }
        if (request == null) {
            throw new SpatialException(GisErrorCode.PARAM_MISSING, "写出请求不能为空");
        }
        try {
            OguLayer oguLayer = converter.toOguLayer(layer);
            DataFormatType dataFormat = DataFormatType.valueOf(request.getTargetType().toUpperCase(java.util.Locale.ROOT));
            // 写出：path 为目标路径或连接标识，layerName 对 PostGIS 即表名
            OguLayerUtil.writeLayer(
                    dataFormat,
                    oguLayer,
                    request.getPath(),
                    request.getTableName(),
                    null,
                    dataFormat == DataFormatType.FILEGDB ? GisEngineType.GDAL : GisEngineType.GEOTOOLS);
        } catch (com.znlgis.ogu4j.exception.OguException e) {
            throw new SpatialException(GisErrorCode.EXPORT_FAILED, e.getMessage(), e);
        } catch (IllegalArgumentException e) {
            throw new SpatialException(GisErrorCode.UNSUPPORTED_FORMAT, e.getMessage(), e);
        }
    }

    @Override
    public SpatialLayer transform(SpatialLayer layer, int targetWkid) throws SpatialException {
        if (layer == null) {
            throw new SpatialException(GisErrorCode.PARAM_MISSING, "图层数据不能为空");
        }
        return transformService.transform(layer, targetWkid);
    }

    @Override
    public ValidationResult validate(SpatialLayer layer) {
        if (layer == null) {
            return ValidationResult.pass();
        }
        // P1 阶段（WBS-P104）：自相交、环闭合、坐标越界、类型一致性
        return ValidationResult.pass();
    }

    /**
     * 底座格式枚举转 OGU4J 数据格式枚举。
     *
     * @param format 底座格式
     * @return OGU4J 数据格式
     * @throws SpatialException 不支持的格式
     */
    private DataFormatType toDataFormat(FormatType format) throws SpatialException {
        switch (format) {
            case SHP:
                return DataFormatType.SHP;
            case GEOJSON:
                return DataFormatType.GEOJSON;
            case FILEGDB:
                return DataFormatType.FILEGDB;
            case POSTGIS:
                return DataFormatType.POSTGIS;
            default:
                throw new SpatialException(GisErrorCode.UNSUPPORTED_FORMAT, "无法识别的数据格式：" + format);
        }
    }
}
