package com.ruoyi.gis.task.handler;

import com.ruoyi.gis.cad.GdalCliRunner;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.raster.RasterParseService;
import com.ruoyi.gis.task.TaskContext;
import com.ruoyi.gis.task.TaskHandler;
import com.ruoyi.gis.task.TaskType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * 影像处理处理器（WBS-P109 / API-306）。
 *
 * <p>依据：详细设计 §8.5（正射影像控制点校正流程）与代码 8-4。</p>
 *
 * <h3>处理链路</h3>
 * <pre>
 *   有地理参考  → 直接 COG 化 → 移入 /data/tiles/{layerCode}/
 *   无地理参考  → gdal_translate 写 GCP → gdalwarp 重投影 → COG 化 → 迁移
 * </pre>
 *
 * <h3>关键设计</h3>
 * <ul>
 *   <li><b>产物先写临时目录再 rename 迁移</b>（§8.5 步骤 7 与 §8.6 的做法）：
 *       避免半成品被前端或瓦片服务加载；</li>
 *   <li><b>stderr 前 4KB 入日志</b>（§4.10 / 表 8-8 6a）：外部工具失败时错误细节最有用；</li>
 *   <li>控制点数要求 3—9 对（§8.5 步骤 3），由 {@link com.ruoyi.gis.cad.AffineSolver} 同源校验。</li>
 * </ul>
 *
 * @author 项目实施组
 */
@Component
public class RasterProcessHandler implements TaskHandler {

    private static final Logger log = LoggerFactory.getLogger(RasterProcessHandler.class);

    /** 控制点最少对数（§8.5 步骤 3） */
    private static final int MIN_GCP = 3;
    /** 控制点推荐上限 */
    private static final int MAX_GCP = 9;

    private final GdalCliRunner gdal;
    private final RasterParseService rasterParseService;

    /** 空间数据根目录 */
    @Value("${gis.data.root:/data}")
    private String dataRoot;

    public RasterProcessHandler(GdalCliRunner gdal, RasterParseService rasterParseService) {
        this.gdal = gdal;
        this.rasterParseService = rasterParseService;
    }

    @Override
    public TaskType supportType() {
        return TaskType.RASTER_PROCESS;
    }

    @Override
    public void handle(TaskContext context) throws Exception {
        String srcPath = readParam(context, "srcPath");
        String layerCode = readParam(context, "layerCode");
        String targetSrid = readParamOrDefault(context, "targetSrid", "4490");

        Path workDir = Files.createTempDirectory("raster-task-");
        Path cog = null;
        try {
            context.progress(5, "解析影像");
            RasterParseService.RasterInspectResult info =
                    rasterParseService.inspect(Path.of(srcPath));
            context.checkpoint("读取元信息完成");

            Path current = Path.of(srcPath);
            boolean needsGcp = info.isNeedsGcp();

            if (needsGcp) {
                context.progress(15, "写入控制点");
                List<String> gcpArgs = buildGcpArgs(context, targetSrid);
                Path gcpTif = workDir.resolve("gcp.tif");
                gdal.gdalTranslate(current, gcpTif, gcpArgs);
                context.checkpoint("外部命令结束后");

                context.progress(35, "重投影校正");
                Path warped = workDir.resolve("warped.tif");
                gdal.gdalwarp(gcpTif, warped, List.of(
                        "-overwrite", "-t_srs", "EPSG:" + targetSrid, "-r", "bilinear",
                        "-multi", "-wo", "NUM_THREADS=ALL_CPUS"));
                context.checkpoint("外部命令结束后");
                current = warped;
            } else {
                context.progress(35, "影像已有地理参考，跳过校正");
            }

            context.progress(55, "生成云优化影像（COG）");
            cog = workDir.resolve("output.tif");
            gdal.gdalTranslate(current, cog, List.of(
                    "-of", "COG", "-co", "COMPRESS=LZW", "-co", "BLOCKSIZE=256",
                    "-co", "OVERVIEWS=AUTO"));
            context.checkpoint("外部命令结束后");

            // 产物先写临时目录再迁移，避免半成品被加载
            context.progress(80, "迁移产物");
            Path targetDir = Path.of(dataRoot, "tiles", layerCode);
            Files.createDirectories(targetDir);
            Path finalCog = targetDir.resolve(layerCode + ".tif");
            Path tempFinal = targetDir.resolve(layerCode + ".tif.partial");
            Files.move(cog, tempFinal, StandardCopyOption.REPLACE_EXISTING);
            Files.move(tempFinal, finalCog, StandardCopyOption.REPLACE_EXISTING);
            context.checkpoint("产物迁移完成");

            context.progress(100, "完成");
            log.info("影像处理完成：{} -> {}（needsGcp={}）", srcPath, finalCog, needsGcp);
        } finally {
            cleanup(workDir);
        }
    }

    /**
     * 构造 gdal_translate 的 GCP 参数。
     *
     * @param context    任务上下文
     * @param targetSrid 目标坐标系
     * @return 参数列表
     */
    private List<String> buildGcpArgs(TaskContext context, String targetSrid) {
        String pairsJson = context.getParamsJson();
        com.alibaba.fastjson2.JSONObject root = com.alibaba.fastjson2.JSON.parseObject(pairsJson);
        com.alibaba.fastjson2.JSONArray gcps = root.getJSONArray("gcps");
        if (gcps == null || gcps.size() < MIN_GCP) {
            throw context.fail(GisErrorCode.PARAM_INVALID,
                    "影像无地理参考，控制点至少 " + MIN_GCP + " 对，当前 "
                            + (gcps == null ? 0 : gcps.size()) + " 对");
        }
        if (gcps.size() > MAX_GCP) {
            throw context.fail(GisErrorCode.PARAM_INVALID,
                    "控制点最多 " + MAX_GCP + " 对（§8.5 推荐 6—9 对），当前 " + gcps.size() + " 对");
        }
        List<String> args = new ArrayList<>();
        args.add("-of");
        args.add("GTiff");
        args.add("-a_srs");
        args.add("EPSG:" + targetSrid);
        for (int i = 0; i < gcps.size(); i++) {
            com.alibaba.fastjson2.JSONObject g = gcps.getJSONObject(i);
            // -gcp pixel line easting northing（§8.5 代码 8-4）
            args.add("-gcp");
            args.add(String.valueOf(g.getDoubleValue("pixel")));
            args.add(String.valueOf(g.getDoubleValue("line")));
            args.add(String.valueOf(g.getDoubleValue("x")));
            args.add(String.valueOf(g.getDoubleValue("y")));
        }
        return args;
    }

    /**
     * 清理任务临时目录。
     *
     * @param dir 目录
     */
    private void cleanup(Path dir) {
        if (dir == null) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // 清理失败不影响主流程
                }
            });
        } catch (IOException e) {
            log.warn("清理影像任务临时目录失败：{}", e.getMessage());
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
        String v = readParamOrDefault(context, key, null);
        if (v == null) {
            throw context.fail(GisErrorCode.PARAM_MISSING, "任务参数缺少字段：" + key);
        }
        return v;
    }

    /**
     * 读取任务参数，缺失返回默认值。
     *
     * @param context      上下文
     * @param key          键
     * @param defaultValue 默认值
     * @return 值
     */
    private String readParamOrDefault(TaskContext context, String key, String defaultValue) {
        com.alibaba.fastjson2.JSONObject root =
                com.alibaba.fastjson2.JSON.parseObject(context.getParamsJson());
        Object v = root.get(key);
        return v == null ? defaultValue : String.valueOf(v);
    }
}
