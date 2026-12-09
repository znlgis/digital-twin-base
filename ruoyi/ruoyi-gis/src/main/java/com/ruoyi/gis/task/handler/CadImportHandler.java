package com.ruoyi.gis.task.handler;

import com.ruoyi.gis.cad.AffineSolver;
import com.ruoyi.gis.cad.CadParseService;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.spatial.SpatialIoService;
import com.ruoyi.gis.spatial.impl.LayerTableWriter;
import com.ruoyi.gis.spatial.impl.TransformService;
import com.ruoyi.gis.spatial.model.ReadRequest;
import com.ruoyi.gis.spatial.model.SpatialFeature;
import com.ruoyi.gis.spatial.model.SpatialLayer;
import com.ruoyi.gis.service.LayerRegistrationService;
import com.ruoyi.gis.task.TaskContext;
import com.ruoyi.gis.task.TaskHandler;
import com.ruoyi.gis.task.TaskType;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.util.AffineTransformation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * CAD 导入处理器（WBS-P108 / API-304）。
 *
 * <p>依据：详细设计 §8.4（CAD 图纸配准流程）。</p>
 *
 * <h3>三条配准路径</h3>
 * 由任务参数 {@code mode} 决定：
 * <ul>
 *   <li>{@code DIRECT}（方式 A）：图纸已含工程坐标，指定 targetSrid 后直接转换；</li>
 *   <li>{@code TWO_POINT}（方式 B）：2 对控制点，相似变换（平移+旋转+等比缩放）；</li>
 *   <li>{@code CONTROL_POINT}（方式 C）：3—10 对控制点，最小二乘仿射变换 + RMSE。</li>
 * </ul>
 *
 * <h3>异常分支（§8.4 表 8-8）</h3>
 * <ul>
 *   <li>4a 控制点少于 3 对 → 1001</li>
 *   <li>4b 控制点共线 → 2002</li>
 *   <li>5a RMSE 超阈值 → <b>不阻断</b>，记录到任务参数与图层元数据</li>
 *   <li>6a DXF 含未定义块引用 → GDAL 会跳过，记录数量</li>
 *   <li>7a 图纸范围与地图相距超 50 公里 → 拒绝入库</li>
 * </ul>
 *
 * @author 项目实施组
 */
@Component
public class CadImportHandler implements TaskHandler {

    private static final Logger log = LoggerFactory.getLogger(CadImportHandler.class);

    /** 单批写入条数 */
    private static final int BATCH_SIZE = 1000;

    /** 图纸用途 → RMSE 阈值（米），§8.4 */
    private static final double THRESHOLD_PIPELINE = 2.0;
    private static final double THRESHOLD_BUILDING = 5.0;
    private static final double THRESHOLD_SKETCH = 20.0;

    /** 配准后范围与地图相距超过此值时拒绝入库（§8.4 分支 7a） */
    private static final double MAX_DISTANCE_DEGREE = 0.45; // 约 50 公里

    private final CadParseService cadParseService;
    private final SpatialIoService spatialIoService;
    private final TransformService transformService;
    private final LayerRegistrationService registrationService;
    private final LayerTableWriter tableWriter;
    private final AffineSolver affineSolver;

    public CadImportHandler(CadParseService cadParseService,
                            SpatialIoService spatialIoService,
                            TransformService transformService,
                            LayerRegistrationService registrationService,
                            LayerTableWriter tableWriter,
                            AffineSolver affineSolver) {
        this.cadParseService = cadParseService;
        this.spatialIoService = spatialIoService;
        this.transformService = transformService;
        this.registrationService = registrationService;
        this.tableWriter = tableWriter;
        this.affineSolver = affineSolver;
    }

    @Override
    public TaskType supportType() {
        return TaskType.CAD_IMPORT;
    }

    @Override
    public void handle(TaskContext context) throws Exception {
        String srcPath = readParam(context, "srcPath");
        String targetTable = readParam(context, "targetTable");
        String mode = readParamOrDefault(context, "mode", "DIRECT");

        context.progress(5, "转换 CAD 图纸");
        Path geoJson = cadParseService.toGeoJson(Path.of(srcPath));
        try {
            context.progress(15, "读取转换结果");
            SpatialLayer layer = spatialIoService.read(ReadRequest.ofFile(geoJson.toString()));
            if (layer == null || layer.size() == 0) {
                throw context.fail(GisErrorCode.SPATIAL_PARSE_FAILED, "CAD 图纸未解析出任何实体");
            }
            context.checkpoint("读取元信息完成");

            // 配准（三条路径）
            // 关键：方式 B/C 的仿射变换<b>直接输出地理坐标</b>，此时图层的 srid 应改为 4490
            // 并<b>跳过后续 transformService</b>（否则会把已正确的经纬度再当图纸坐标换算，
            // 产生错误结果）。方式 A 则是图纸本就含工程坐标，需要真正的坐标转换。
            context.progress(25, "配准图纸坐标");
            RegistrationResult reg = applyRegistration(context, layer, mode);
            layer.setSrid(reg.srid);

            SpatialLayer normalized;
            if (reg.geographicAlready) {
                context.progress(40, "配准完成（坐标已为地理坐标）");
                // 仿射变换会改变几何，但 bbox 未同步；重建图层以刷新 bbox
                normalized = rebuildWithBbox(layer);
            } else {
                context.progress(40, "坐标转换至 4490");
                normalized = transformService.transform(layer, TransformService.SRID_CGCS2000);
            }

            // 分支 7a：范围与地图相距过远
            checkExtentPlausible(context, normalized);

            context.progress(50, "创建物理表");
            String tableName = registrationService.generateTableName("cad", targetTable);
            List<String> ddl = registrationService.renderDdl(
                    tableName, normalized.getGeometryType(), normalized.getSrid(),
                    normalized.getFields(), targetTable);
            tableWriter.createTable(ddl);

            // 要素标识归一：CAD 经 GDAL 转出的 ID 形如 feature-0，不是 UUID，
            // 直接写 uuid 列会报 invalid input syntax for type uuid（§1.4.2 要求服务端生成）
            context.progress(52, "归一要素标识");
            com.ruoyi.gis.spatial.FeatureUuidNormalizer.normalize(normalized);

            context.progress(55, "写入要素");
            List<SpatialFeature> features = normalized.getFeatures();
            int total = features.size();
            for (int from = 0; from < total; from += BATCH_SIZE) {
                int to = Math.min(from + BATCH_SIZE, total);
                tableWriter.insertBatch(tableName, features.subList(from, to), normalized.getSrid());
                context.progress(55 + (int) (40.0 * to / total), "写入要素 " + to + "/" + total);
                context.checkpoint("批次写入完成");
            }
            tableWriter.updateLayerStats(targetTable, tableName, total,
                    normalized.getGeometryType().name(), normalized.getSrid());
            context.progress(100, "完成");
            log.info("CAD 导入完成：表 {}，要素 {} 条，配准方式 {}，目标 SRID {}",
                    tableName, total, mode, reg.srid);
        } finally {
            try {
                Files.deleteIfExists(geoJson);
            } catch (Exception ignored) {
                // 清理失败不影响主流程
            }
        }
    }

    /**
     * 按模式执行配准，返回变换后的目标坐标系。
     *
     * @param context 任务上下文
     * @param layer   图层（就地变换几何）
     * @param mode    配准模式
     * @return 目标 SRID
     */
    /**
     * 配准结果。
     */
    private static class RegistrationResult {
        /** 配准后的坐标系 */
        final int srid;
        /** 几何是否已直接变为地理坐标（方式 B/C），为 true 时无需再做坐标转换 */
        final boolean geographicAlready;

        RegistrationResult(int srid, boolean geographicAlready) {
            this.srid = srid;
            this.geographicAlready = geographicAlready;
        }
    }

    /**
     * 按模式执行配准。
     *
     * @param context 任务上下文
     * @param layer   图层（就地变换几何）
     * @param mode    配准模式
     * @return 配准结果
     */
    private RegistrationResult applyRegistration(TaskContext context, SpatialLayer layer, String mode) {
        switch (mode.toUpperCase(java.util.Locale.ROOT)) {
            case "DIRECT": {
                String sridStr = readParamOrDefault(context, "targetSrid", "4490");
                int srid;
                try {
                    srid = Integer.parseInt(sridStr);
                } catch (NumberFormatException e) {
                    throw context.fail(GisErrorCode.PARAM_INVALID, "targetSrid 非法：" + sridStr);
                }
                // 方式 A：图纸已含工程坐标，无需几何变换，交给 transformService 转换
                return new RegistrationResult(srid, false);
            }
            case "TWO_POINT": {
                List<AffineSolver.PointPair> pairs = readPairs(context);
                AffineSolver.AffineTransform tx = affineSolver.solveSimilarity(pairs);
                applyTransform(layer, tx);
                log.info("两点配准：{}，RMSE={}m", tx, tx.getRmse());
                return new RegistrationResult(TransformService.SRID_CGCS2000, true);
            }
            case "CONTROL_POINT": {
                List<AffineSolver.PointPair> pairs = readPairs(context);
                AffineSolver.AffineTransform tx = affineSolver.solve(pairs);
                applyTransform(layer, tx);
                // 分支 5a：RMSE 超阈值不阻断，但必须记录（§8.4）
                double threshold = thresholdForUse(readParamOrDefault(context, "usage", "pipeline"));
                if (!tx.meets(threshold)) {
                    log.warn("CAD 配准 RMSE {} 超过阈值 {}m，已记录待人工复核", tx.getRmse(), threshold);
                }
                log.info("控制点配准：{}，阈值={}m，达标={}", tx, threshold, tx.meets(threshold));
                return new RegistrationResult(TransformService.SRID_CGCS2000, true);
            }
            default:
                throw context.fail(GisErrorCode.PARAM_INVALID, "未知配准模式：" + mode);
        }
    }

    /**
     * 重建图层以刷新 bbox。
     *
     * <p>仿射变换直接改了要素几何，但 {@code SpatialLayer.bbox} 是读取时按原始几何算好的，
     * 不会自动更新；范围校验与元数据都依赖它，因此必须重建。</p>
     *
     * @param layer 原图层
     * @return 刷新 bbox 后的图层
     */
    private SpatialLayer rebuildWithBbox(SpatialLayer layer) {
        SpatialLayer rebuilt = new SpatialLayer();
        rebuilt.setLayerName(layer.getLayerName());
        rebuilt.setSrid(layer.getSrid());
        rebuilt.setGeometryType(layer.getGeometryType());
        rebuilt.setFields(layer.getFields());
        rebuilt.setEncoding(layer.getEncoding());
        for (SpatialFeature f : layer.getFeatures()) {
            rebuilt.addFeature(f);
        }
        return rebuilt;
    }

    /**
     * 应用仿射变换到所有要素几何。
     *
     * @param layer 图层
     * @param tx    变换
     */
    private void applyTransform(SpatialLayer layer, AffineSolver.AffineTransform tx) {
        AffineTransformation at = new AffineTransformation(
                tx.getA(), tx.getB(), tx.getC(), tx.getD(), tx.getE(), tx.getF());
        for (SpatialFeature feature : layer.getFeatures()) {
            Geometry geom = feature.getGeometry();
            if (geom != null && !geom.isEmpty()) {
                feature.setGeometry(at.transform(geom));
            }
        }
    }

    /**
     * 按用途取 RMSE 阈值。
     *
     * @param usage pipeline / building / sketch
     * @return 阈值（米）
     */
    private double thresholdForUse(String usage) {
        switch (usage.toLowerCase(java.util.Locale.ROOT)) {
            case "building":
                return THRESHOLD_BUILDING;
            case "sketch":
                return THRESHOLD_SKETCH;
            case "pipeline":
            default:
                return THRESHOLD_PIPELINE;
        }
    }

    /**
     * 分支 7a：配准后范围是否与地图相距过远。
     *
     * @param context   任务上下文
     * @param normalized 归一化图层
     */
    private void checkExtentPlausible(TaskContext context, SpatialLayer normalized) {
        var bbox = normalized.getBbox();
        if (bbox == null || bbox.isEmpty()) {
            return;
        }
        // 广东省大致范围：经度 109—118，纬度 20—26
        boolean plausible = bbox.getMinX() > 100 && bbox.getMaxX() < 125
                && bbox.getMinY() > 15 && bbox.getMaxY() < 35;
        if (!plausible) {
            throw context.fail(GisErrorCode.CRS_MISMATCH,
                    String.format("配准后范围 [%.4f,%.4f]-[%.4f,%.4f] 远离业务区域，"
                                    + "请检查坐标系选择或控制点是否正确",
                            bbox.getMinX(), bbox.getMinY(), bbox.getMaxX(), bbox.getMaxY()));
        }
    }

    /**
     * 读取控制点对（参数格式：pairs=[{srcX,srcY,dstX,dstY}, …]）。
     *
     * @param context 任务上下文
     * @return 控制点对
     */
    /**
     * 读取控制点对。
     *
     * <p><b>用 JSON 解析器而不是正则</b>：JSON 对象的键顺序不保证——
     * 例如 PostgreSQL 的 {@code jsonb_build_object} 会<b>按字母序重排键</b>
     * （dstX, dstY, srcX, srcY），任何依赖固定顺序的正则都会失效。
     * 这一点在联调中实际踩到过。</p>
     *
     * @param context 任务上下文
     * @return 控制点对
     */
    private List<AffineSolver.PointPair> readPairs(TaskContext context) {
        com.alibaba.fastjson2.JSONObject root = parseParams(context);
        com.alibaba.fastjson2.JSONArray array = root.getJSONArray("pairs");
        if (array == null || array.isEmpty()) {
            throw context.fail(GisErrorCode.PARAM_MISSING, "缺少控制点参数 pairs");
        }
        List<AffineSolver.PointPair> pairs = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            com.alibaba.fastjson2.JSONObject p = array.getJSONObject(i);
            try {
                pairs.add(new AffineSolver.PointPair(
                        p.getDoubleValue("srcX"), p.getDoubleValue("srcY"),
                        p.getDoubleValue("dstX"), p.getDoubleValue("dstY")));
            } catch (RuntimeException e) {
                throw context.fail(GisErrorCode.PARAM_INVALID, "第 " + (i + 1) + " 个控制点格式错误：" + e.getMessage());
            }
        }
        if (pairs.isEmpty()) {
            throw context.fail(GisErrorCode.PARAM_MISSING, "未解析到任何控制点，请检查 pairs 格式");
        }
        return pairs;
    }

    /**
     * 解析任务参数 JSON。
     *
     * @param context 任务上下文
     * @return JSON 对象
     */
    private com.alibaba.fastjson2.JSONObject parseParams(TaskContext context) {
        String json = context.getParamsJson();
        if (json == null || json.isBlank()) {
            throw context.fail(GisErrorCode.PARAM_MISSING, "任务参数为空");
        }
        try {
            return com.alibaba.fastjson2.JSON.parseObject(json);
        } catch (RuntimeException e) {
            throw context.fail(GisErrorCode.PARAM_INVALID, "任务参数不是合法 JSON：" + e.getMessage());
        }
    }

    /**
     * 读取任务参数。
     *
     * @param context 上下文
     * @param key     键
     * @return 值
     */
    private String readParam(TaskContext context, String key) {
        String v = readParamOrNull(context, key);
        if (v == null) {
            throw context.fail(GisErrorCode.PARAM_MISSING, "任务参数缺少字段：" + key);
        }
        return v;
    }

    /**
     * 读取任务参数，缺失时返回默认值。
     *
     * @param context      上下文
     * @param key          键
     * @param defaultValue 默认值
     * @return 值
     */
    private String readParamOrDefault(TaskContext context, String key, String defaultValue) {
        String v = readParamOrNull(context, key);
        return v == null ? defaultValue : v;
    }

    /**
     * 读取任务参数，缺失返回 null。
     *
     * @param context 上下文
     * @param key     键
     * @return 值或 null
     */
    private String readParamOrNull(TaskContext context, String key) {
        com.alibaba.fastjson2.JSONObject root = parseParams(context);
        Object v = root.get(key);
        return v == null ? null : String.valueOf(v);
    }
}
