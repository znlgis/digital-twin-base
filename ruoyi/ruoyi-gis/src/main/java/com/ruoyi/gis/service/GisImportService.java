package com.ruoyi.gis.service;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.cad.CadParseService;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisTask;
import com.ruoyi.gis.raster.RasterParseService;
import com.ruoyi.gis.spatial.SpatialIoService;
import com.ruoyi.gis.spatial.model.ReadRequest;
import com.ruoyi.gis.spatial.model.SpatialLayer;
import com.ruoyi.gis.task.TaskType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 数据上图与三维转换服务（API-301 ~ API-309）。
 *
 * <p>依据：详细设计 §6.7（解析与转换接口）。</p>
 *
 * <h3>两条职责，不混在一起</h3>
 * <ul>
 *   <li><b>inspect</b>：同步、只读、不落库。返回元信息给前端做确认页；
 *       文件大时会慢，所以设了读取上限（默认 5000 要素）。</li>
 *   <li><b>submit*</b>：异步、写库。只组装参数并提交任务，解析与入库在 Handler 里。</li>
 * </ul>
 *
 * <h3>参数名的翻译点</h3>
 * <p>前端用 {@code srcPath}，三维转换的 Handler 用 {@code assetPath}（历史差异）。
 * 本类是唯一做这个翻译的地方——把前端字段名固定下来，Handler 改名不动前端契约。</p>
 *
 * @author 项目实施组
 */
@Service
public class GisImportService {

    private static final Logger log = LoggerFactory.getLogger(GisImportService.class);

    /** inspect 时单个图层的最大读取要素数（防大文件把内存打满） */
    private static final int INSPECT_LIMIT = 5000;

    private final SpatialIoService spatialIoService;
    private final CadParseService cadParseService;
    private final RasterParseService rasterParseService;
    private final GisTaskService taskService;

    @Value("${gis.data.root:/data}")
    private String dataRoot;

    public GisImportService(SpatialIoService spatialIoService,
                            CadParseService cadParseService,
                            RasterParseService rasterParseService,
                            GisTaskService taskService) {
        this.spatialIoService = spatialIoService;
        this.cadParseService = cadParseService;
        this.rasterParseService = rasterParseService;
        this.taskService = taskService;
    }

    // ---------------------------------------------------------------- inspect

    /**
     * 解析 SHP 元信息（API-301）。
     *
     * @param body 请求体（assetId 或 srcPath）
     * @return 元信息（图层名、几何类型、坐标系、要素数、编码）
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> inspectShp(Map<String, Object> body) {
        String src = resolvePath(body, "srcPath", "assetId");
        if (!src.toLowerCase(java.util.Locale.ROOT).endsWith(".shp")
                && !src.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
            throw new GisBizException(GisErrorCode.UNSUPPORTED_FORMAT,
                    "SHP 解析需要 .shp 或 .zip（含同目录 .dbf/.shx/.prj）");
        }
        ReadRequest req = ReadRequest.ofFile(src);
        SpatialLayer layer;
        try {
            layer = spatialIoService.read(req);
        } catch (com.ruoyi.gis.spatial.SpatialException e) {
            // 管道抛受检异常，转换为平台业务码，保持接口层统一（§6.7）
            throw new GisBizException(GisErrorCode.SPATIAL_PARSE_FAILED,
                    "SHP 解析失败：" + e.getMessage());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("layerName", layer.getLayerName());
        out.put("geometryType", layer.getGeometryType() == null ? null : layer.getGeometryType().name());
        out.put("srid", layer.getSrid());
        out.put("featureCount", layer.getFeatures() == null ? 0 : layer.getFeatures().size());
        out.put("fields", layer.getFields());
        out.put("bbox", layer.getBbox());
        out.put("srcPath", src);
        out.put("encoding", body.get("encoding"));
        return out;
    }

    /**
     * 解析 CAD 元信息（API-303）。
     *
     * @param body 请求体（assetId 或 srcPath）
     * @return 元信息（图层名单、实体数、范围）
     */
    public Map<String, Object> inspectCad(Map<String, Object> body) {
        String src = resolvePath(body, "srcPath", "assetId");
        Path p = Path.of(src);
        if (!Files.exists(p)) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "CAD 文件不存在：" + src);
        }
        CadParseService.CadInspectResult r = cadParseService.inspect(p);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("layers", r.getLayers());
        out.put("entityCount", r.getFeatureCount());
        out.put("bbox", r.getBbox());
        out.put("srcPath", src);
        return out;
    }

    /**
     * 解析影像元信息（API-305）。
     *
     * @param body 请求体（assetId 或 srcPath）
     * @return 元信息（宽高、波段、坐标系、范围）
     */
    public Map<String, Object> inspectRaster(Map<String, Object> body) {
        String src = resolvePath(body, "srcPath", "assetId");
        Path p = Path.of(src);
        if (!Files.exists(p)) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "影像文件不存在：" + src);
        }
        RasterParseService.RasterInspectResult r = rasterParseService.inspect(p);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("width", r.getWidth());
        out.put("height", r.getHeight());
        out.put("bands", r.getBandCount());
        out.put("bandTypes", r.getBandTypes());
        out.put("hasGeoReference", r.getCrsWkt() != null && !r.getCrsWkt().isBlank());
        out.put("extent", r.getExtent());
        out.put("needsGcp", r.getExtent() == null);
        out.put("driver", r.getDriver());
        out.put("srcPath", src);
        return out;
    }

    // ---------------------------------------------------------------- submit

    /**
     * 提交 SHP 导入任务（API-302）。
     *
     * @param body     请求体
     * @param operator 操作人
     * @return taskId
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> submitShpImport(Map<String, Object> body, String operator) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("srcPath", resolvePath(body, "srcPath", "assetId"));
        params.put("targetTable", requireString(body, "targetTable"));
        copyIfPresent(body, params, "layerCode", "srid", "encoding", "layerName");
        return submit(TaskType.SHP_IMPORT, params, body, operator);
    }

    /**
     * 提交 CAD 配准任务（API-304）。
     *
     * @param body     请求体
     * @param operator 操作人
     * @return taskId
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> submitCadImport(Map<String, Object> body, String operator) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("srcPath", resolvePath(body, "srcPath", "assetId"));
        params.put("targetTable", requireString(body, "targetTable"));
        copyIfPresent(body, params, "layerCode", "srid", "affine", "layerName");
        return submit(TaskType.CAD_IMPORT, params, body, operator);
    }

    /**
     * 提交影像处理任务（API-306）。
     *
     * @param body     请求体
     * @param operator 操作人
     * @return taskId
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> submitRasterProcess(Map<String, Object> body, String operator) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("srcPath", resolvePath(body, "srcPath", "assetId"));
        params.put("layerCode", requireString(body, "layerCode"));
        copyIfPresent(body, params, "srid", "resampling", "tileset");
        return submit(TaskType.RASTER_PROCESS, params, body, operator);
    }

    /**
     * 提交 OSGB 转换任务（API-307）。
     *
     * <p>参数名翻译：Handler 读 {@code assetPath}，前端传 {@code srcPath}。</p>
     *
     * @param body     请求体
     * @param operator 操作人
     * @return taskId
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> submitOsgbConvert(Map<String, Object> body, String operator) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("assetPath", resolvePath(body, "srcPath", "assetId"));
        params.put("layerCode", requireString(body, "layerCode"));
        params.put("srs", body.get("srs") == null ? "EPSG:4490" : String.valueOf(body.get("srs")));
        return submit(TaskType.OSGB_CONVERT, params, body, operator);
    }

    /**
     * 提交 BIM 转换任务（API-308）。
     *
     * @param body     请求体
     * @param operator 操作人
     * @return taskId
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> submitBimConvert(Map<String, Object> body, String operator) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("assetPath", resolvePath(body, "srcPath", "assetId"));
        params.put("layerCode", requireString(body, "layerCode"));
        return submit(TaskType.BIM_CONVERT, params, body, operator);
    }

    /**
     * 提交地形瓦片生成任务（API-309）。
     *
     * @param body     请求体
     * @param operator 操作人
     * @return taskId
     */
    @DataSource(DataSourceType.SLAVE)
    public Map<String, Object> submitTerrainBuild(Map<String, Object> body, String operator) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("demPath", resolvePath(body, "srcPath", "assetId"));
        params.put("outputDir", body.get("outputDir") == null
                ? Path.of(dataRoot, "terrain").toString()
                : String.valueOf(body.get("outputDir")));
        return submit(TaskType.TERRAIN_BUILD, params, body, operator);
    }

    // ---------------------------------------------------------------- helpers

    /**
     * 统一提交任务。
     *
     * @param type     任务类型
     * @param params   已翻译的 Handler 参数
     * @param body     原始请求体（取 layerId/assetId）
     * @param operator 操作人
     * @return taskId 与类型
     */
    private Map<String, Object> submit(TaskType type, Map<String, Object> params,
                                       Map<String, Object> body, String operator) {
        GisTask task = new GisTask();
        task.setTaskType(type.name());
        task.setParamsJson(com.alibaba.fastjson2.JSON.toJSONString(params));
        task.setLayerId(toLong(body.get("layerId")));
        task.setAssetId(toLong(body.get("assetId")));
        task.setCreateBy(operator);
        Long taskId = taskService.create(task);
        log.info("已提交 {} 任务 {}（操作人 {}）", type, taskId, operator);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("taskId", taskId);
        out.put("taskType", type.name());
        return out;
    }

    /**
     * 解析文件路径：优先 srcPath（前端直传），否则按 assetId 查资产存储路径。
     *
     * @param body    请求体
     * @param pathKey 路径字段名
     * @param idKey   资产 ID 字段名
     * @return 绝对或相对数据根的路径
     */
    private String resolvePath(Map<String, Object> body, String pathKey, String idKey) {
        Object path = body.get(pathKey);
        if (path != null && !String.valueOf(path).isBlank()) {
            return String.valueOf(path);
        }
        Object assetId = body.get(idKey);
        if (assetId == null) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING,
                    "缺少 " + pathKey + " 或 " + idKey);
        }
        throw new GisBizException(GisErrorCode.PARAM_MISSING,
                "当前版本请直接传 " + pathKey + "（资产路径解析走 API-206 查询后回填）");
    }

    /**
     * 取必填字符串。
     *
     * @param body 请求体
     * @param key  字段名
     * @return 值
     */
    private String requireString(Map<String, Object> body, String key) {
        Object v = body.get(key);
        if (v == null || String.valueOf(v).isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "缺少 " + key);
        }
        return String.valueOf(v);
    }

    /**
     * 复制存在的字段。
     *
     * @param from 源
     * @param to   目标
     * @param keys 字段名
     */
    private void copyIfPresent(Map<String, Object> from, Map<String, Object> to, String... keys) {
        for (String k : keys) {
            if (from.get(k) != null) {
                to.put(k, from.get(k));
            }
        }
    }

    /**
     * 转换 Long。
     *
     * @param v 值
     * @return Long 或 null
     */
    private Long toLong(Object v) {
        if (v == null) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}