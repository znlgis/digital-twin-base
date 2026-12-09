package com.ruoyi.gis.cad;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * GDAL 命令行封装。
 *
 * <p>依据：详细设计 §4.10（外部命令封装）。CAD 解析与影像处理都需要 GDAL CLI，
 * 因为 OGU4J 只支持 SHP/GeoJSON/FileGDB/PostGIS 等格式，<b>不支持 DXF 与栅格</b>。</p>
 *
 * <h3>为什么要封装</h3>
 * <ul>
 *   <li><b>超时控制</b>：外部进程可能挂死（大文件、损坏数据），必须能杀；</li>
 *   <li><b>退出码与错误归一</b>：GDAL 失败时错误在 stderr，需要提取并转成业务错误码 2014；</li>
 *   <li><b>可测试</b>：命令构造与执行分离，便于单元测试断言参数。</li>
 * </ul>
 *
 * <h3>安全</h3>
 * 所有参数以列表传入 {@link ProcessBuilder}，<b>不经过 shell 拼接</b>，
 * 避免文件名中的特殊字符导致命令注入。
 *
 * @author 项目实施组
 */
@Component
public class GdalCliRunner {

    private static final Logger log = LoggerFactory.getLogger(GdalCliRunner.class);

    /** GDAL 可执行文件前缀（Windows 下为 ogr2ogr.exe，Linux 为 ogr2ogr） */
    @Value("${gis.gdal.bin:}")
    private String gdalBin;

    /** 默认可执行名：由 GDAL 安装目录或 PATH 决定 */
    @Value("${gis.gdal.ogr2ogr:ogr2ogr}")
    private String ogr2ogrCommand;

    /** 默认可执行名 */
    @Value("${gis.gdal.ogrinfo:ogrinfo}")
    private String ogrinfoCommand;

    /** gdalinfo 可执行名 */
    @Value("${gis.gdal.gdalinfo:gdalinfo}")
    private String gdalinfoCommand;

    /** gdal_translate 可执行名 */
    @Value("${gis.gdal.gdal_translate:gdal_translate}")
    private String gdalTranslateCommand;

    /** gdalwarp 可执行名 */
    @Value("${gis.gdal.gdalwarp:gdalwarp}")
    private String gdalwarpCommand;

    /** 命令超时（秒） */
    @Value("${gis.gdal.timeout-seconds:600}")
    private long timeoutSeconds;

    /**
     * 执行 ogr2ogr 格式转换。
     *
     * @param source      源文件
     * @param target      目标文件
     * @param targetFormat 目标驱动名，如 GeoJSON
     * @param extraArgs   额外参数（可为空）
     * @return 进程标准输出
     */
    public String ogr2ogr(Path source, Path target, String targetFormat, List<String> extraArgs) {
        List<String> cmd = new ArrayList<>();
        cmd.add(resolve(ogr2ogrCommand));
        cmd.add("-f");
        cmd.add(targetFormat);
        if (extraArgs != null) {
            cmd.addAll(extraArgs);
        }
        cmd.add(target.toString());
        cmd.add(source.toString());
        return run(cmd, "格式转换");
    }

    /**
     * 执行 ogrinfo 查询元信息（-so -al 形式）。
     *
     * @param target 目标文件
     * @return 标准输出
     */
    public String ogrinfoSummary(Path target) {
        List<String> cmd = new ArrayList<>();
        cmd.add(resolve(ogrinfoCommand));
        cmd.add("-so");
        cmd.add("-al");
        cmd.add(target.toString());
        return run(cmd, "元信息查询");
    }

    /**
     * 执行 gdalinfo 并取 JSON 输出（GDAL 3.x 支持 {@code -json}）。
     *
     * @param target 影像路径
     * @return JSON 文本
     */
    public String gdalinfoJson(Path target) {
        List<String> cmd = new ArrayList<>();
        cmd.add(resolve(gdalinfoCommand));
        cmd.add("-json");
        cmd.add(target.toString());
        return run(cmd, "影像元信息查询");
    }

    /**
     * 执行 gdal_translate。
     *
     * @param source 源文件
     * @param target 目标文件
     * @param args   额外参数（如 -gcp、-of、-co）
     * @return 标准输出
     */
    public String gdalTranslate(Path source, Path target, List<String> args) {
        List<String> cmd = new ArrayList<>();
        cmd.add(resolve(gdalTranslateCommand));
        if (args != null) {
            cmd.addAll(args);
        }
        cmd.add(source.toString());
        cmd.add(target.toString());
        return run(cmd, "影像转换");
    }

    /**
     * 执行 gdalwarp。
     *
     * @param source 源文件
     * @param target 目标文件
     * @param args   额外参数
     * @return 标准输出
     */
    public String gdalwarp(Path source, Path target, List<String> args) {
        List<String> cmd = new ArrayList<>();
        cmd.add(resolve(gdalwarpCommand));
        if (args != null) {
            cmd.addAll(args);
        }
        cmd.add(source.toString());
        cmd.add(target.toString());
        return run(cmd, "影像重投影");
    }

    /**
     * 执行命令。
     *
     * @param command 命令与参数列表
     * @param purpose 用途（用于错误信息）
     * @return 标准输出
     */
    /**
     * 执行外部命令（通用入口，供 3D 转换等非 GDAL 工具复用）。
     *
     * @param command 命令与参数
     * @param purpose 用途（用于错误提示）
     * @return 标准输出
     */
    public String run(List<String> command, String purpose) {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(false);
        log.debug("执行 GDAL 命令：{}", String.join(" ", command));
        Process process;
        try {
            process = pb.start();
        } catch (IOException e) {
            throw new GisBizException(GisErrorCode.EXTERNAL_TOOL_FAILED,
                    "无法启动 GDAL（" + command.get(0) + "）：" + e.getMessage(), e);
        }
        try {
            String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new GisBizException(GisErrorCode.EXTERNAL_TOOL_FAILED,
                        "GDAL " + purpose + "超时（" + timeoutSeconds + " 秒）");
            }
            int exit = process.exitValue();
            if (exit != 0) {
                String detail = stderr.isBlank() ? stdout : stderr;
                throw new GisBizException(GisErrorCode.EXTERNAL_TOOL_FAILED,
                        "GDAL " + purpose + "失败（退出码 " + exit + "）：" + truncate(detail, 500));
            }
            return stdout;
        } catch (IOException e) {
            process.destroyForcibly();
            throw new GisBizException(GisErrorCode.EXTERNAL_TOOL_FAILED,
                    "读取 GDAL 输出失败：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new GisBizException(GisErrorCode.EXTERNAL_TOOL_FAILED,
                    "GDAL " + purpose + "被中断");
        }
    }

    /**
     * 解析可执行文件路径（可选前缀目录）。
     *
     * @param command 可执行名
     * @return 完整路径或原名
     */
    private String resolve(String command) {
        if (gdalBin == null || gdalBin.isBlank()) {
            return command;
        }
        return Path.of(gdalBin, command).toString();
    }

    /**
     * 截断长文本（错误信息入日志与任务表，不宜过长）。
     *
     * @param s      文本
     * @param maxLen 上限
     * @return 截断后文本
     */
    private String truncate(String s, int maxLen) {
        if (s == null) {
            return "";
        }
        String t = s.trim();
        return t.length() <= maxLen ? t : t.substring(0, maxLen) + "…";
    }
}
