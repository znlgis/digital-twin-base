package com.ruoyi.gis.task.handler;

import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.spatial.SpatialException;
import com.ruoyi.gis.spatial.SpatialIoService;
import com.ruoyi.gis.spatial.impl.LayerTableWriter;
import com.ruoyi.gis.spatial.impl.TransformService;
import com.ruoyi.gis.spatial.model.GeometryType;
import com.ruoyi.gis.spatial.model.ReadRequest;
import com.ruoyi.gis.spatial.model.SpatialLayer;
import com.ruoyi.gis.spatial.crs.CrsInferenceResult;
import com.ruoyi.gis.spatial.model.ValidationResult;
import com.ruoyi.gis.service.LayerRegistrationService;
import com.ruoyi.gis.task.TaskContext;
import com.ruoyi.gis.task.TaskHandler;
import com.ruoyi.gis.task.TaskType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * SHP 导入处理器（WBS-P107）。
 *
 * <p>依据：详细设计 §8.3（SHP 数据上图流程）。
 * 流程：读 SHP → 坐标系归一（4490）→ 几何校验 → 建物理表 → 批量写 PostGIS → 更新图层元数据。</p>
 *
 * <h3>检查点</h3>
 * 按文档约定在关键位置调用 {@link TaskContext#checkpoint(String)}：
 * 解包完成（读取完成）、每批次写入完成、产物迁移完成。
 *
 * <h3>坐标系策略</h3>
 * 源数据坐标系以 prj 为准；缺失或无法识别时<b>不做默认兜底</b>（DR-04），
 * 直接失败并提示人工指定（错误码 2002）。
 *
 * @author 项目实施组
 */
@Component
public class ShpImportHandler implements TaskHandler {

    private static final Logger log = LoggerFactory.getLogger(ShpImportHandler.class);

    /** 单批写入条数 */
    private static final int BATCH_SIZE = 1000;

    private final SpatialIoService spatialIoService;
    private final TransformService transformService;
    private final LayerRegistrationService registrationService;
    private final LayerTableWriter tableWriter;
    private final com.ruoyi.gis.spatial.crs.CrsInferenceService crsInferenceService;

    public ShpImportHandler(SpatialIoService spatialIoService,
                            TransformService transformService,
                            LayerRegistrationService registrationService,
                            LayerTableWriter tableWriter,
                            com.ruoyi.gis.spatial.crs.CrsInferenceService crsInferenceService) {
        this.spatialIoService = spatialIoService;
        this.transformService = transformService;
        this.registrationService = registrationService;
        this.tableWriter = tableWriter;
        this.crsInferenceService = crsInferenceService;
    }

    @Override
    public TaskType supportType() {
        return TaskType.SHP_IMPORT;
    }

    @Override
    public void handle(TaskContext context) throws Exception {
        // 参数：srcPath（相对 /data）、targetTable、targetSrid、layerId
        String srcPath = readParam(context, "srcPath");
        String targetTable = readParam(context, "targetTable");

        context.progress(5, "读取 SHP");
        SpatialLayer layer;
        try {
            layer = spatialIoService.read(ReadRequest.ofFile(srcPath));
        } catch (SpatialException e) {
            throw context.fail(e.getErrorCode(), e.getMessage());
        }
        if (layer == null || layer.size() == 0) {
            throw context.fail(GisErrorCode.SPATIAL_PARSE_FAILED, "SHP 未解析出任何要素");
        }
        // 检查点 1：读取完成
        context.checkpoint("读取元信息完成");

        // 坐标系识别（§4.5 四级策略 + 交叉校验）
        // 注意：适配层在 .prj 缺失时会注入占位 prj 让读取通过，
        // 因此这里的 layer.getSrid() 可能来自占位声明，必须以推断结果为准。
        context.progress(12, "识别坐标系");
        CrsInferenceResult crsResult = inferCrs(context, layer, srcPath);
        if (!crsResult.isConfirmed()) {
            // §4.5【坐标纪律】：不允许"猜不出来就用 4490"
            throw context.fail(GisErrorCode.CRS_RECOGNIZE_FAILED,
                    "坐标系无法确定：" + crsResult.getEvidence()
                            + "；候选 " + formatCandidates(crsResult.getCandidates()));
        }
        if (!crsResult.isAutoApplicable()) {
            // 中/低置信度：虽能定出 EPSG，但按规范仍须用户确认
            throw context.fail(GisErrorCode.CRS_RECOGNIZE_FAILED,
                    "坐标系需人工确认（" + crsResult.getConfidence() + "）：" + crsResult.getEvidence()
                            + "；推断 EPSG:" + crsResult.getEpsg());
        }
        // 以推断结果覆盖（占位 prj 可能带来错误的 4490）
        layer.setSrid(crsResult.getEpsg());

        context.progress(15, "坐标转换至 4490");
        SpatialLayer normalized = transformService.transform(layer, TransformService.SRID_CGCS2000);

        // 几何质量校验
        context.progress(25, "几何质量校验");
        ValidationResult validation = spatialIoService.validate(normalized);
        if (validation != null && validation.hasBlocking()) {
            String detail = validation.getIssues().stream().limit(3)
                    .map(i -> i.getCode() + ":" + i.getMessage())
                    .reduce((a, b) -> a + "; " + b).orElse("几何校验未通过");
            throw context.fail(GisErrorCode.GEOMETRY_VALIDATE_FAILED, detail);
        }

        // 要素标识归一：详细设计 §1.4.2 规定 feature_uuid 由服务端生成 UUID v4，
        // 而 SHP/GeoJSON 的原始 ID（如 sample_poi.1）不是 UUID，直接入库会报
        // "invalid input syntax for type uuid"。原始 ID 保留到属性 source_id 便于溯源。
        context.progress(30, "归一要素标识");
        int generated = com.ruoyi.gis.spatial.FeatureUuidNormalizer.normalize(normalized);
        log.debug("任务 {} 要素标识归一：生成 {} 个 UUID", context.getTaskId(), generated);

        // 建表（动态 DDL）
        context.progress(35, "创建物理表");
        String tableName = registrationService.generateTableName("import", targetTable);
        java.util.List<String> ddl = registrationService.renderDdl(
                tableName, normalized.getGeometryType(), normalized.getSrid(),
                normalized.getFields(), targetTable);
        tableWriter.createTable(ddl);

        // 批量写入
        context.progress(40, "写入要素");
        int total = normalized.size();
        int written = 0;
        java.util.List<com.ruoyi.gis.spatial.model.SpatialFeature> features = normalized.getFeatures();
        for (int from = 0; from < total; from += BATCH_SIZE) {
            int to = Math.min(from + BATCH_SIZE, total);
            tableWriter.insertBatch(tableName, features.subList(from, to), normalized.getSrid());
            written = to;
            int pct = 40 + (int) (55.0 * written / total);
            context.progress(pct, "写入要素 " + written + "/" + total);
            // 检查点 2：每批写入完成
            context.checkpoint("批次写入完成");
        }

        context.progress(98, "更新图层元数据");
        tableWriter.updateLayerStats(targetTable, tableName, written,
                normalized.getGeometryType().name(), normalized.getSrid());

        // 检查点 3：产物迁移完成
        context.checkpoint("产物迁移完成");
        context.progress(100, "完成");
        log.info("SHP 导入完成：表 {}，要素 {} 条，几何类型 {}", tableName, written, normalized.getGeometryType());
    }

    /**
     * 推断坐标系。
     *
     * @param context 任务上下文
     * @param layer   图层
     * @param srcPath SHP 路径（用于读取 .prj 原始内容）
     * @return 推断结果
     */
    private CrsInferenceResult inferCrs(TaskContext context, SpatialLayer layer, String srcPath) {
        String prjWkt = readPrjWkt(srcPath);
        return crsInferenceService.infer(layer, prjWkt);
    }

    /**
     * 读取 .prj 原始内容。
     *
     * @param shpPath SHP 路径
     * @return WKT 内容；不存在或读取失败返回 null
     */
    private String readPrjWkt(String shpPath) {
        int dot = shpPath.lastIndexOf('.');
        String stem = dot > 0 ? shpPath.substring(0, dot) : shpPath;
        for (String name : new String[]{stem + ".prj", stem + ".PRJ"}) {
            java.nio.file.Path p = java.nio.file.Path.of(name);
            if (java.nio.file.Files.exists(p)) {
                try {
                    return java.nio.file.Files.readString(p);
                } catch (java.io.IOException e) {
                    log.warn("读取 .prj 失败：{}", e.getMessage());
                    return null;
                }
            }
        }
        return null;
    }

    /**
     * 格式化候选列表（用于错误信息，便于用户直接看到可选坐标系）。
     *
     * @param candidates 候选
     * @return 可读字符串
     */
    private String formatCandidates(java.util.List<com.ruoyi.gis.spatial.crs.CrsCandidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return "无";
        }
        return candidates.stream()
                .map(c -> "EPSG:" + c.getEpsg() + "(" + c.getLabel() + ")")
                .reduce((a, b) -> a + "、" + b)
                .orElse("无");
    }

    /**
     * 归一要素标识为 UUID v4。
     *
     * <p>源数据 ID 若不是合法 UUID，则生成新 UUID 并把原值写入 {@code source_id} 属性。
     * 已是合法 UUID 的保持不变（保证重复导入同一数据时主键稳定）。</p>
     *
     * @param layer 图层（就地修改）
     * @return 新生成的 UUID 数量
     */
    private int normalizeFeatureUuids(SpatialLayer layer) {
        int generated = 0;
        if (layer.getFeatures() == null) {
            return 0;
        }
        for (com.ruoyi.gis.spatial.model.SpatialFeature feature : layer.getFeatures()) {
            String original = feature.getFeatureUuid();
            if (isUuid(original)) {
                continue;
            }
            if (original != null && !original.isBlank()) {
                feature.put("source_id", original);
            }
            feature.setFeatureUuid(java.util.UUID.randomUUID().toString());
            generated++;
        }
        return generated;
    }

    /**
     * 判断字符串是否为合法 UUID。
     *
     * @param value 待判定值
     * @return true 表示合法 UUID
     */
    private boolean isUuid(String value) {
        if (value == null || value.length() != 36) {
            return false;
        }
        try {
            java.util.UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * 读取任务参数。
     *
     * @param context 任务上下文
     * @param key     参数名
     * @return 参数值
     */
    private String readParam(TaskContext context, String key) {
        String json = context.getParamsJson();
        if (json == null || json.isBlank()) {
            throw context.fail(GisErrorCode.PARAM_MISSING, "任务参数为空，缺少 " + key);
        }
        // 轻量解析：避免为一个字段引入 ObjectMapper 依赖开销
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + key + "\"\\s*:\\s*\"([^\"]+)\"")
                .matcher(json);
        if (m.find()) {
            return m.group(1);
        }
        throw context.fail(GisErrorCode.PARAM_MISSING, "任务参数缺少字段：" + key);
    }
}
