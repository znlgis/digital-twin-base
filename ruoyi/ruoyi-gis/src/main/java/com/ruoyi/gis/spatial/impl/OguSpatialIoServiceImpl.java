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
            try {
                staged = encodingStager.stage(java.nio.file.Path.of(request.getPath()), detection);
                readPath = staged.getShpPath().toString();
            } catch (java.io.IOException | RuntimeException ex) {
                log.warn("SHP 编码注入失败，按原路径读取：{}", ex.getMessage());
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
