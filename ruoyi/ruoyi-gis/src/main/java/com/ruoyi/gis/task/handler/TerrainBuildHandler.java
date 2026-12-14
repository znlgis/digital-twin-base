package com.ruoyi.gis.task.handler;

import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.task.TaskContext;
import com.ruoyi.gis.task.TaskHandler;
import com.ruoyi.gis.task.TaskType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 地形瓦片生成（API-309 / WBS-P203）。
 *
 * <p>把 DEM 切成 quantized-mesh 地形瓦片，供 Cesium 三维场景加载。</p>
 *
 * <h3>为什么必须有这个处理器</h3>
 * <p>{@code TaskType.TERRAIN_BUILD} 从 P2 阶段就声明了配额与超时，但一直没有对应 Handler。
 * 派发器按 {@code handlers.keySet()} 拉取任务，没有 Handler 的类型永远不会被捞走——
 * 提交上来的地形任务会一直是 PENDING，前端进度条永远卡在 0%。
 * 这比「报错」更难排查：没有任何日志。本类是补上这个缺口。</p>
 *
 * <h3>外部工具缺失时的行为</h3>
 * <p>地形切片依赖外部工具（默认 {@code ctb-tile}，可配置）。工具不存在时**明确失败**并提示
 * 具体缺什么、怎么装，不做静默跳过——静默跳过会让验收时以为「生成成功但没产物」。</p>
 *
 * @author 项目实施组
 */
@Component
public class TerrainBuildHandler implements TaskHandler {

    private static final Logger log = LoggerFactory.getLogger(TerrainBuildHandler.class);

    /** 地形切片可执行文件（ctb-tile / gdal2srtmtiles 等，可配置） */
    @Value("${gis.terrain.bin:ctb-tile}")
    private String terrainBin;

    /** 单次外部命令超时（分钟），默认 120 */
    @Value("${gis.terrain.timeout-minutes:120}")
    private int timeoutMinutes;

    @Override
    public TaskType supportType() {
        return TaskType.TERRAIN_BUILD;
    }

    @Override
    public void handle(TaskContext context) throws Exception {
        String demPath = readParam(context, "demPath");
        String outputDir = readParam(context, "outputDir");
        context.log("INFO", "校验输入", "DEM=" + demPath + " 输出=" + outputDir);

        Path dem = Path.of(demPath);
        if (!Files.exists(dem)) {
            throw context.fail(GisErrorCode.PARAM_INVALID, "DEM 文件不存在：" + demPath);
        }
        context.checkpoint("读取元信息完成");

        Path out = Path.of(outputDir);
        Files.createDirectories(out);

        // 1) 工具可用性检查：缺失时直接给出安装提示，不静默跳过
        context.progress(10, "检查地形切片工具");
        if (!toolAvailable()) {
            throw context.fail(GisErrorCode.EXTERNAL_TOOL_FAILED,
                    "未找到地形切片工具 " + terrainBin + "。请安装 ctb-tile 或改用 gdal2srtmtiles，"
                            + "并通过 gis.terrain.bin 指定可执行文件路径（本机无工具时无法生成地形瓦片）");
        }

        // 2) 执行切片
        context.progress(20, "生成地形瓦片");
        context.checkpoint("外部命令启动前");
        ProcessBuilder pb = new ProcessBuilder(List.of(
                terrainBin,
                "-o", out.toString(),
                "--output-format", "Terrain",
                dem.toString()));
        pb.redirectErrorStream(true);
        Process process = pb.start();
        StringBuilder output = new StringBuilder();
        try (var reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(process.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                output.append(line).append('\n');
                // 切片工具按行输出进度，截断避免日志爆炸
                if (output.length() > 8192) {
                    output.delete(0, 4096);
                }
            }
        }
        boolean finished = process.waitFor(Math.max(1, timeoutMinutes), TimeUnit.MINUTES);
        if (!finished) {
            process.destroyForcibly();
            throw context.fail(GisErrorCode.TASK_EXECUTE_TIMEOUT,
                    "地形切片超时（" + timeoutMinutes + " 分钟）");
        }
        context.checkpoint("外部命令结束后");

        int exit = process.exitValue();
        if (exit != 0) {
            context.log("ERROR", "切片失败", "exit=" + exit + " " + output);
            throw context.fail(GisErrorCode.EXTERNAL_TOOL_FAILED,
                    "地形切片失败（exit=" + exit + "）：" + tail(output.toString(), 500));
        }

        // 3) 产物校验：目录必须有文件，否则视为失败（避免"成功但没产物"）
        context.progress(90, "校验产物");
        long produced;
        try (var stream = Files.walk(out)) {
            produced = stream.filter(Files::isRegularFile).count();
        }
        if (produced == 0) {
            throw context.fail(GisErrorCode.CONVERT_PRODUCT_INVALID,
                    "切片命令返回成功但未生成任何文件，请检查 DEM 是否有效：" + demPath);
        }
        context.checkpoint("产物迁移完成");
        context.log("INFO", "完成", "生成 " + produced + " 个地形瓦片文件");
        context.progress(100, "地形瓦片生成完成");
    }

    /**
     * 外部工具是否可用。
     *
     * <p>用 {@code --version} 探测而不是 {@code which}：Windows 下 which 不可用，
     * 且能顺带验证可执行文件本身能跑起来（找到了但缺动态库的情况拦得住）。</p>
     *
     * @return 可用为 true
     */
    private boolean toolAvailable() {
        try {
            Process p = new ProcessBuilder(terrainBin, "--version")
                    .redirectErrorStream(true).start();
            boolean done = p.waitFor(10, TimeUnit.SECONDS);
            if (!done) {
                p.destroyForcibly();
                return false;
            }
            return true;
        } catch (java.io.IOException e) {
            log.warn("地形切片工具不可用：{}", e.getMessage());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * 读取必需参数。
     *
     * @param context 上下文
     * @param key     参数名
     * @return 参数值
     */
    private String readParam(TaskContext context, String key) {
        com.alibaba.fastjson2.JSONObject root =
                com.alibaba.fastjson2.JSON.parseObject(context.getParamsJson());
        Object v = root == null ? null : root.get(key);
        if (v == null || String.valueOf(v).isBlank()) {
            throw context.fail(GisErrorCode.PARAM_MISSING, "任务参数缺少字段：" + key);
        }
        return String.valueOf(v);
    }

    /**
     * 截取输出尾部（错误信息只保留最有用的最后一段）。
     *
     * @param text 全文
     * @param max  最大长度
     * @return 尾部片段
     */
    private String tail(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(text.length() - max);
    }
}