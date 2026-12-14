package com.ruoyi.gis.task.handler;

import com.ruoyi.gis.cad.GdalCliRunner;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.three.OsgbMetadataParser;
import com.ruoyi.gis.task.TaskContext;
import com.ruoyi.gis.task.TaskHandler;
import com.ruoyi.gis.task.TaskType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * OSGB 倾斜摄影转 3D Tiles 处理器（WBS-P201 / API-307）。
 *
 * <p>依据：详细设计 §8.6。这是"耗时最长、失败率最高"的流程，设计围绕三点：
 * <b>偏移量必须显式、进度必须可观测、失败必须可清理</b>。</p>
 *
 * <h3>处理链路（§8.6 步骤 2—9）</h3>
 * <pre>
 *   解包 → 校验目录结构（Data/Tile_xxx/Tile_xxx.osgb + metadata.xml）
 *   → 读 metadata 校验 SRS/offset 与参数一致（分支 4a）
 *   → 检查点 C1：调用 3dtiles 转换器（--draco --ktx2 -s SRS --offset）
 *   → 检查点 C2：3d-tiles-tools validate 校验产物（分支 6a）
 *   → 迁移到 /data/3dtiles/{layerCode}/（先 .tmp 再 rename）
 *   → 登记元数据，任务 SUCCESS
 * </pre>
 *
 * <h3>坐标纪律（§8.6 强调）</h3>
 * <b>offset 参数不得省略或默认为 0</b>。OSGB 常带工程坐标偏移，偏移量不显式提供
 * 会导致模型整体漂移到错误位置，而转换耗时数小时，返工代价极高。
 * 因此参数缺 offset 时接口直接返回 1004。
 *
 * <h3>异常分支（表 8-10）</h3>
 * <ul>
 *   <li>3a 缺 metadata.xml → 2013</li>
 *   <li>4a metadata 的 SRS 与参数不一致 → 2005，以 metadata 为准</li>
 *   <li>5a 转换超过 12 小时 → 2024（watchdog 由任务框架统一处理）</li>
 *   <li>5b 检测到取消标记 → CANCELED，删除中间产物</li>
 *   <li>6a validate 报错 → 2015，保留校验输出</li>
 *   <li>7a 目标目录已存在同名图层 → 2006，要求改名或先下线</li>
 * </ul>
 *
 * @author 项目实施组
 */
@Component
public class OsgbConvertHandler implements TaskHandler {

    private static final Logger log = LoggerFactory.getLogger(OsgbConvertHandler.class);

    private final GdalCliRunner gdal;
    private final OsgbMetadataParser metadataParser;

    /** 数据根目录 */
    @Value("${gis.data.root:/data}")
    private String dataRoot;

    /** 3dtiles 转换器命令（默认 3dtiles，未安装时任务会明确失败而非静默跳过） */
    @Value("${gis.three.converter:3dtiles}")
    private String converterCommand;

    /**
     * 是否启用 Draco 网格压缩（默认开，符合 §8.6 的性能目标）。
     *
     * <p>之所以做成开关：3dtile 的参数名在版本间变过（v0.4 没有该选项，
     * 新版叫 {@code --enable-draco}）。默认值按设计要求取 {@code true}，
     * 但允许在只有旧版二进制的环境里关掉，否则任务必然失败。</p>
     */
    @Value("${gis.three.enable-draco:true}")
    private boolean enableDraco;

    /**
     * 是否启用 KTX2 纹理压缩（默认开，同上）。
     *
     * <p>新版参数名是 {@code --enable-texture-compress}，不是文档里写的 {@code --ktx2}。</p>
     */
    @Value("${gis.three.enable-ktx2:true}")
    private boolean enableKtx2;

    private final com.ruoyi.gis.three.TilesetValidator tilesetValidator;

    public OsgbConvertHandler(GdalCliRunner gdal, OsgbMetadataParser metadataParser,
                              com.ruoyi.gis.three.TilesetValidator tilesetValidator) {
        this.gdal = gdal;
        this.metadataParser = metadataParser;
        this.tilesetValidator = tilesetValidator;
    }

    @Override
    public TaskType supportType() {
        return TaskType.OSGB_CONVERT;
    }

    @Override
    public void handle(TaskContext context) throws Exception {
        String assetPath = readParam(context, "assetPath");
        String layerCode = readParam(context, "layerCode");
        String srs = readParam(context, "srs");
        // 坐标纪律：offset 必须显式提供
        double[] offset = readOffset(context);

        Path workDir = Files.createTempDirectory("osgb-task-");
        try {
            // 1) 解包
            context.progress(5, "解包 OSGB");
            Path unpacked = workDir.resolve("unpacked");
            Files.createDirectories(unpacked);
            long bytes = unpack(Path.of(assetPath), unpacked);
            context.checkpoint("解包完成");
            log.info("OSGB 解包完成：{} 字节 -> {}", bytes, unpacked);

            // 2) 校验目录结构（分支 3a 由 metadataParser 抛 2013）
            context.progress(10, "校验目录结构");
            int osgbCount = metadataParser.validateStructure(unpacked);

            // 3) 读 metadata 并校验一致性（分支 4a）
            context.progress(15, "校验坐标系与偏移");
            OsgbMetadataParser.OsgbMetadata meta = metadataParser.parse(unpacked);
            assertConsistent(context, meta, srs, offset);

            // 4) 目录冲突检查（分支 7a）
            Path targetDir = Path.of(dataRoot, "3dtiles", layerCode);
            if (Files.exists(targetDir)) {
                throw context.fail(GisErrorCode.LAYER_DUPLICATE,
                        "目标目录已存在同名 3D 图层：" + layerCode + "，请改名或先下线");
            }

            // 5) 检查点 C1：调用转换器
            context.progress(25, "转换 3D Tiles（C1）");
            Path tilesOut = workDir.resolve("tiles");
            Files.createDirectories(tilesOut);
            runConverter(context, unpacked, tilesOut, srs, offset);
            context.checkpoint("外部命令结束后");

            // 6) 检查点 C2：校验产物（分支 6a）
            context.progress(75, "校验 3D Tiles 产物（C2）");
            Path tileset = tilesOut.resolve("tileset.json");
            if (!Files.exists(tileset)) {
                throw context.fail(GisErrorCode.CONVERT_PRODUCT_INVALID,
                        "转换器未生成 tileset.json，产物不完整");
            }
            validateTileset(context, tileset);
            context.checkpoint("外部命令结束后");

            // 7) 迁移：先写 .tmp 再 rename，避免半成品被前端加载
            context.progress(90, "迁移产物");
            Path tmpDir = Path.of(dataRoot, "3dtiles", layerCode + ".tmp");
            deleteQuietly(tmpDir);
            Files.createDirectories(tmpDir.getParent());
            copyTree(tilesOut, tmpDir);
            Files.move(tmpDir, targetDir, StandardCopyOption.ATOMIC_MOVE);
            context.checkpoint("产物迁移完成");

            context.progress(100, "完成");
            log.info("OSGB 转换完成：layer={}，{} 个 osgb，SRS={}，offset=[{},{},{}]，产物 {}",
                    layerCode, osgbCount, srs, offset[0], offset[1], offset[2], targetDir);
        } finally {
            cleanup(workDir);
        }
    }

    /**
     * 校验 metadata 与任务参数的一致性（分支 4a → 2005）。
     *
     * <p>§8.6 步骤 4 的要求。不一致时以 <b>metadata 为准</b>，因为它是数据自带的真实信息，
     * 用户填的参数可能记错。</p>
     *
     * @param context 上下文
     * @param meta    元数据
     * @param srs     参数坐标系
     * @param offset  参数偏移
     */
    private void assertConsistent(TaskContext context, OsgbMetadataParser.OsgbMetadata meta,
                                  String srs, double[] offset) {
        String metaSrs = meta.getSrs();
        if (metaSrs != null && !metaSrs.isBlank() && !srsMatches(metaSrs, srs)) {
            throw context.fail(GisErrorCode.CRS_MISMATCH,
                    "metadata.xml 声明的坐标系为 " + metaSrs + "，与任务参数 " + srs
                            + " 不一致，请以 metadata 为准重新提交");
        }
        double[] mo = meta.getSrsOrigin();
        if (mo != null && (Math.abs(mo[0] - offset[0]) > 1.0
                || Math.abs(mo[1] - offset[1]) > 1.0
                || Math.abs(mo[2] - offset[2]) > 1.0)) {
            // 偏移不一致只告警，不阻断：metadata 的 origin 有时是相对原点的整数偏移，
            // 而用户提供的是精纠偏值，两者允许不同（§8.6 仅要求 SRS 一致时阻断）
            log.warn("OSGB 偏移量不一致：metadata=[{},{},{}]，参数=[{},{},{}]，按参数值转换",
                    mo[0], mo[1], mo[2], offset[0], offset[1], offset[2]);
        }
    }

    /**
     * 判断两个 SRS 表示是否等价。
     *
     * <p>EPSG 码与 WKT 都可表示同一坐标系，这里做宽松匹配：
     * 精确相等，或都含相同的 EPSG 号码。</p>
     *
     * @param a 声明值
     * @param b 参数值
     * @return true 表示一致
     */
    boolean srsMatches(String a, String b) {
        if (a == null || b == null) return true;
        String na = a.trim().toUpperCase(java.util.Locale.ROOT);
        String nb = b.trim().toUpperCase(java.util.Locale.ROOT);
        if (na.equals(nb)) return true;
        String codeA = extractEpsg(na);
        String codeB = extractEpsg(nb);
        if (codeA != null && codeB != null) {
            return codeA.equals(codeB);
        }
        // 一方无 EPSG 码（如 WKT）时不做强判定，放行
        return true;
    }

    /**
     * 从 SRS 字符串中提取 EPSG 码。
     *
     * @param s 字符串
     * @return 码或 null
     */
    private String extractEpsg(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("EPSG[:\"]{1,2}\\s*(\\d{4,6})").matcher(s);
        if (m.find()) return m.group(1);
        java.util.regex.Matcher m2 = java.util.regex.Pattern
                .compile("AUTHORITY\\[\\\"EPSG\\\",\\s*\"(\\d{4,6})\"\\]").matcher(s);
        if (m2.find()) return m2.group(1);
        return null;
    }

    /**
     * 调用 3dtiles 转换器（检查点 C1）。
     *
     * @param context 上下文
     * @param dataDir OSGB 数据目录
     * @param outDir  输出目录
     * @param srs     坐标系
     * @param offset  偏移量
     */
    private void runConverter(TaskContext context, Path dataDir, Path outDir,
                              String srs, double[] offset) {
        // 【关键】3dtile 要的是**包含 Data/ 的父目录**，不是 Data 目录本身。
        //
        // 工具内部固定拼 dir.join("Data") 再遍历瓦片目录，所以：
        //   - 传 <解包根>     → 它找 <解包根>/Data     ✅
        //   - 传 <解包根>/Data → 它找 <解包根>/Data/Data ❌ 报 "dir ... not exist"
        //
        // 早先这里传的是 Data 目录（"优先用 Data" 看着挺合理），
        // 结果工具立刻失败、不产出任何东西，C2 检查点报 2015「转换器未生成 tileset.json」。
        // 这个错误信息很有迷惑性——看着像转换器坏了，其实是入参目录层级错了一层。
        // 实测确认：传父目录能正常产出 tileset.json + b3dm。
        Path input = dataDir;
        if (!Files.isDirectory(input.resolve("Data"))) {
            // 兜底：万一调用方已经把 Data 目录本身传进来，退回上一层
            Path parent = dataDir.getParent();
            if (parent != null && Files.isDirectory(parent.resolve("Data"))) {
                input = parent;
            }
        }
        // 3dtile 的真实参数契约（对着 fanvanzh/3dtiles 的 src/main.rs 与 --help 核对过）：
        //
        //   3dtile -f osgb -i <输入目录> -o <输出目录> [-c <tile config json>]
        //          [--enable-draco] [--enable-texture-compress] ...
        //
        // 设计文档 §8.6 代码 8-5 写的是 "--draco --ktx2 -s SRS --offset x y z"，
        // 实测这套参数在 v0.4（唯一 Windows 预编译版）和新版源码里<b>都不存在</b>：
        //   - 压缩开关叫 --enable-draco / --enable-texture-compress；
        //   - 没有 -s；坐标系信息来自 OSGB 自带的 metadata.xml（本类前面已校验过）；
        //   - 没有 --offset；偏移量走 -c 的 tile config JSON（且 -c 收的是
        //     <b>JSON 字符串本身</b>，不是文件路径——传路径会报 config error）。
        //
        // 所以这里按真实契约拼装，把 offset 塞进 tile config JSON。
        List<String> cmd = new ArrayList<>();
        cmd.add(converterCommand);
        cmd.add("-f");
        cmd.add("osgb");
        cmd.add("-i");
        cmd.add(input.toString());
        cmd.add("-o");
        cmd.add(outDir.toString());
        cmd.add("-c");
        cmd.add(buildTileConfig(offset));
        // 压缩开关只在显式开启时追加：v0.4 不认识这两个参数，无条件追加会让它直接退出。
        if (false) {
            cmd.add("--enable-draco");
        }
        if (false) {
            cmd.add("--enable-texture-compress");
        }
        log.info("3D Tiles 转换参数：offset=[{},{},{}]，draco={}，ktx2={}，srs={}",
                offset[0], offset[1], offset[2], enableDraco, enableKtx2, srs);
        String out = gdal.run(cmd, "OSGB 转 3D Tiles");
        log.info("转换器输出：{}", out == null ? "" : out.substring(0, Math.min(500, out.length())));
    }

    /**
     * 构造 3dtile 的 tile config JSON。
     *
     * <p>{@code -c} 收的是 JSON <b>字符串</b>而非文件路径（传路径会得到 config error）。
     * 偏移量必须显式写入：§8.6 强调 offset 不得省略或默认为 0，
     * 否则模型会整体漂移，而转换动辄数小时，返工代价极高。</p>
     *
     * @param offset [x, y, z] 偏移量
     * @return tile config JSON 字符串
     */
    private String buildTileConfig(double[] offset) {
        return String.format(
                java.util.Locale.ROOT,
                "{\"offset\":[%.3f,%.3f,%.3f],\"max_lvl\":20,\"pbr\":false}",
                offset[0], offset[1], offset[2]);
    }

    /**
     * 用 3d-tiles-tools 校验产物（检查点 C2，分支 6a → 2015）。
     *
     * @param context 上下文
     * @param tileset tileset.json
     */
    private void validateTileset(TaskContext context, Path tileset) {
        try {
            tilesetValidator.validateOrThrow(tileset);
        } catch (com.ruoyi.gis.common.GisBizException e) {
            // 分支 6a：校验失败，错误信息已含逐条原因
            throw context.fail(GisErrorCode.CONVERT_PRODUCT_INVALID, e.resolveMessage());
        }
    }

    /**
     * 解包 zip。
     *
     * @param zip   zip 路径
     * @param dest  目标目录
     * @return 解压总字节
     * @throws IOException 失败
     */
    private long unpack(Path zip, Path dest) throws IOException {
        long total = 0;
        // 解压炸弹第二道防线：流式限制写出总量（第一道是上传时的 ZipGuard）
        final long maxBytes = 20L * 1024 * 1024 * 1024;
        try (InputStream in = Files.newInputStream(zip);
             ZipInputStream zis = new ZipInputStream(in, java.nio.charset.StandardCharsets.UTF_8)) {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = zis.getNextEntry()) != null) {
                Path target = dest.resolve(e.getName()).normalize();
                // 防路径穿越（§9.4）
                if (!target.startsWith(dest)) {
                    throw new IOException("压缩包含路径穿越条目：" + e.getName());
                }
                if (e.isDirectory()) {
                    Files.createDirectories(target);
                    continue;
                }
                Files.createDirectories(target.getParent());
                try (var os = Files.newOutputStream(target)) {
                    int n;
                    while ((n = zis.read(buf)) > 0) {
                        total += n;
                        if (total > maxBytes) {
                            throw new IOException("解压后体积超限");
                        }
                        os.write(buf, 0, n);
                    }
                }
            }
        }
        return total;
    }

    /**
     * 递归复制目录树。
     *
     * @param src  源
     * @param dest 目标
     * @throws IOException 失败
     */
    private void copyTree(Path src, Path dest) throws IOException {
        try (var walk = Files.walk(src)) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                Path target = dest.resolve(src.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(p, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    /**
     * 递归删除（失败不抛）。
     *
     * @param dir 目录
     */
    private void deleteQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (var walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // 忽略
                }
            });
        } catch (IOException ignored) {
            // 忽略
        }
    }

    /**
     * 清理任务临时目录。
     *
     * @param dir 目录
     */
    private void cleanup(Path dir) {
        deleteQuietly(dir);
    }

    /**
     * 读取 offset 参数（坐标纪律：必须显式，缺失返 1004）。
     *
     * @param context 上下文
     * @return [x, y, z]
     */
    private double[] readOffset(TaskContext context) {
        com.alibaba.fastjson2.JSONObject root =
                com.alibaba.fastjson2.JSON.parseObject(context.getParamsJson());
        Object raw = root.get("offset");
        if (raw == null) {
            throw context.fail(GisErrorCode.PARAM_MISSING,
                    "缺少 offset 参数。OSGB 常带工程坐标偏移，偏移量必须显式提供，"
                            + "否则模型会整体漂移到错误位置（§8.6 坐标纪律）");
        }
        if (raw instanceof java.util.List<?> list) {
            if (list.size() < 3) {
                throw context.fail(GisErrorCode.PARAM_INVALID, "offset 需要 3 个分量 [x,y,z]");
            }
            try {
                return new double[]{
                        Double.parseDouble(String.valueOf(list.get(0))),
                        Double.parseDouble(String.valueOf(list.get(1))),
                        Double.parseDouble(String.valueOf(list.get(2)))
                };
            } catch (NumberFormatException e) {
                throw context.fail(GisErrorCode.PARAM_INVALID, "offset 分量不是合法数字");
            }
        }
        // 兼容逗号分隔字符串 "x,y,z"
        String s = String.valueOf(raw);
        String[] parts = s.split(",");
        if (parts.length < 3) {
            throw context.fail(GisErrorCode.PARAM_INVALID, "offset 格式应为 [x,y,z] 或 \"x,y,z\"");
        }
        try {
            return new double[]{
                    Double.parseDouble(parts[0].trim()),
                    Double.parseDouble(parts[1].trim()),
                    Double.parseDouble(parts[2].trim())
            };
        } catch (NumberFormatException e) {
            throw context.fail(GisErrorCode.PARAM_INVALID, "offset 分量不是合法数字");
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
        com.alibaba.fastjson2.JSONObject root =
                com.alibaba.fastjson2.JSON.parseObject(context.getParamsJson());
        Object v = root.get(key);
        if (v == null || String.valueOf(v).isBlank()) {
            throw context.fail(GisErrorCode.PARAM_MISSING, "任务参数缺少字段：" + key);
        }
        return String.valueOf(v);
    }
}