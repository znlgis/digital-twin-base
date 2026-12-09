package com.ruoyi.gis.spatial;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/**
 * SHP 编码注入器。
 *
 * <p>负责把 {@link EncodingDetector} 的判定结果"喂"给 OGU4J，而不修改源数据、也不改动上游代码。</p>
 *
 * <h3>为什么需要它</h3>
 * OGU4J 的 {@code ShpUtil.check()} 只认 {@code .cpg} 与 LDID=0x4D，其它情况一律回退 UTF-8。
 * 当检测器判定为 GBK 而 OGU4J 会选 UTF-8 时（LDID=0x03 / 0x00 / 未知的国内数据，正是 DR-03 场景），
 * 直接调用必然乱码。
 *
 * <h3>做法</h3>
 * 在临时目录里为同名 .shp/.shx/.dbf/.prj 建立<b>硬链接</b>（同盘零拷贝），
 * 并写入一个内容为判定编码的 {@code .cpg} 文件，然后让 OGU4J 读临时路径。
 * 读取结束后清理临时目录。
 *
 * <p>硬链接失败（跨盘/权限）时自动回退为复制，优先保证功能可用。
 * 源目录始终只读，不会被改动。</p>
 *
 * @author 项目实施组
 */
@Component
public class ShpEncodingStager {

    private static final Logger log = LoggerFactory.getLogger(ShpEncodingStager.class);

    /** SHP 数据集必需文件 */
    private static final String[] REQUIRED = {".shp", ".shx", ".dbf", ".prj"};

    /**
     * 暂存结果，关闭时清理临时目录。
     */
    public static class Staged implements AutoCloseable {
        private final Path shpPath;
        private final Path stagingDir;
        private final boolean staged;
        private final EncodingDetector.Detection detection;

        Staged(Path shpPath, Path stagingDir, boolean staged, EncodingDetector.Detection detection) {
            this.shpPath = shpPath;
            this.stagingDir = stagingDir;
            this.staged = staged;
            this.detection = detection;
        }

        /** 供 OGU4J 读取的 SHP 路径 */
        public Path getShpPath() {
            return shpPath;
        }

        /** 是否经过临时目录注入 */
        public boolean isStaged() {
            return staged;
        }

        public EncodingDetector.Detection getDetection() {
            return detection;
        }

        @Override
        public void close() {
            if (!staged || stagingDir == null) {
                return;
            }
            try (var walk = Files.walk(stagingDir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try {
                        Files.deleteIfExists(p);
                    } catch (IOException ignored) {
                        // 清理失败不影响主流程
                    }
                });
            } catch (IOException e) {
                log.warn("清理 SHP 暂存目录失败：{}", e.getMessage());
            }
        }
    }

    /**
     * 按检测结果准备可读路径。
     *
     * <p>若 OGU4J 依据自身逻辑会选中相同编码，则直接返回原路径（零开销）；
     * 否则在临时目录注入 {@code .cpg} 后返回临时路径。</p>
     *
     * @param shpPath  SHP 源路径
     * @param detection 检测结果
     * @return 可供读取的路径句柄（必须 close）
     * @throws IOException 准备失败
     */
    public Staged stage(Path shpPath, EncodingDetector.Detection detection) throws IOException {
        return stage(shpPath, detection, null);
    }

    /**
     * 按检测结果准备可读路径，并可选注入占位 .prj。
     *
     * <p><b>为什么需要占位 .prj</b>：OGU4J 的 {@code ShpUtil.check()} 把 .prj 列为必需文件，
     * 缺失时直接抛"缺少必要文件：.prj"，读取阶段就失败——导致设计 §4.5 的
     * 三级（坐标范围）/四级（字段命名）推断策略<b>永远没有机会执行</b>。</p>
     *
     * <p>处置：.prj 缺失时在临时目录写入一份占位 WKT（内容为 CGCS2000 地理坐标，
     * 仅用于让 OGU4J 完成读取），<b>真实的坐标系由 CrsInferenceService 依据
     * 坐标范围与命名线索判定，绝不采用这份占位声明</b>。源目录不变。</p>
     *
     * @param shpPath        SHP 源路径
     * @param detection      编码检测结果
     * @param placeholderPrj 占位 .prj 内容；为 null 表示不注入
     * @return 可供读取的路径句柄（必须 close）
     * @throws IOException 准备失败
     */
    public Staged stage(Path shpPath, EncodingDetector.Detection detection,
                        String placeholderPrj) throws IOException {
        Charset target = detection.getCharset();
        Charset oguWouldPick = whatOgu4jWouldPick(shpPath);
        // 需要注入占位 .prj 的两种情形：
        //   1) 源数据缺少 .prj（OGU4J 必需文件校验会失败）
        //   2) 源 .prj 存在但 OGU4J 不支持其声明（standardizeCRS 抛"不支持的坐标系"，
        //      例如 Esri 风格的 Web Mercator Auxiliary Sphere WKT）
        // 两种情形都需要覆盖/补齐为占位 prj，让 OGU4J 只负责读出几何与属性。
        boolean needPrj = placeholderPrj != null;

        if (target.equals(oguWouldPick) && !needPrj) {
            // 与 OGU4J 自带逻辑一致且 .prj 可用，无需注入
            return new Staged(shpPath, null, false, detection);
        }

        Path dir = Files.createTempDirectory("shp-enc-");
        // 只用文件名（不含目录）：shpPath 可能是相对路径，直接 resolve 会造出嵌套目录
        String fileName = shpPath.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        String baseName = dot > 0 ? fileName.substring(0, dot) : fileName;
        for (String ext : REQUIRED) {
            Path src = resolveSibling(shpPath, ext);
            if (src == null) {
                continue;
            }
            Path dst = dir.resolve(baseName + ext);
            // 占位 prj 稍后写入，先跳过硬链接旧的（否则会覆盖占位内容）
            if (".prj".equals(ext) && needPrj) {
                continue;
            }
            linkOrCopy(src, dst);
        }
        // 注入 .cpg：内容为 Charset 名称，OGU4J 会用 Charset.forName 解析
        Files.writeString(dir.resolve(baseName + ".cpg"), target.name(), StandardCharsets.UTF_8);

        // 可选：注入占位 .prj 让 OGU4J 的必需文件校验通过
        if (needPrj) {
            Files.writeString(dir.resolve(baseName + ".prj"), placeholderPrj, StandardCharsets.UTF_8);
            log.info("SHP 已注入占位 .prj 以允许读取（原 .prj 缺失或超出 OGU4J 支持范围）；"
                    + "真实坐标系将由推断服务从原始 .prj 判定");
        }

        Path stagedShp = dir.resolve(baseName + ".shp");
        log.info("SHP 编码注入：{} -> {}（OGU4J 默认会选 {}）",
                shpPath.getFileName(), target.name(), oguWouldPick.name());
        return new Staged(stagedShp, dir, true, detection);
    }

    /**
     * 复现 OGU4J {@code ShpUtil.check()} 的选择逻辑，用于判断是否需要注入。
     *
     * @param shpPath SHP 路径
     * @return OGU4J 会选择的编码
     */
    Charset whatOgu4jWouldPick(Path shpPath) {
        Path cpg = resolveSibling(shpPath, ".cpg");
        if (cpg != null) {
            try {
                String name = Files.readString(cpg).trim();
                if (!name.isEmpty()) {
                    return Charset.forName(name);
                }
            } catch (IOException | RuntimeException e) {
                // OGU4J 在 .cpg 非法时会抛异常，这里保守视为未知，走注入路径
                return StandardCharsets.UTF_8;
            }
        }
        Path dbf = resolveSibling(shpPath, ".dbf");
        if (dbf != null) {
            try (var in = Files.newInputStream(dbf)) {
                byte[] head = new byte[30];
                int total = 0;
                int n;
                while (total < 30 && (n = in.read(head, total, 30 - total)) > 0) {
                    total += n;
                }
                if (total >= 30 && (head[29] & 0xFF) == 0x4D) {
                    return EncodingDetector.GBK;
                }
            } catch (IOException e) {
                return StandardCharsets.UTF_8;
            }
        }
        return StandardCharsets.UTF_8;
    }

    /**
     * 建立硬链接，失败回退复制。
     *
     * @param src 源文件
     * @param dst 目标文件
     * @throws IOException 两者都失败
     */
    private void linkOrCopy(Path src, Path dst) throws IOException {
        try {
            Files.createLink(dst, src);
            return;
        } catch (IOException | UnsupportedOperationException e) {
            log.debug("硬链接失败，回退复制：{}", e.getMessage());
        }
        Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * 解析同名兄弟文件（大小写不敏感）。
     *
     * @param shpPath SHP 路径
     * @param suffix  扩展名（小写）
     * @return 存在的路径，找不到返回 null
     */
    private Path resolveSibling(Path shpPath, String suffix) {
        Path base = Path.of(stemOf(shpPath));
        Path lower = Path.of(base + suffix);
        if (Files.exists(lower)) {
            return lower;
        }
        Path upper = Path.of(base + suffix.toUpperCase(Locale.ROOT));
        return Files.exists(upper) ? upper : null;
    }

    /**
     * 取不含扩展名的路径前缀。
     *
     * @param path 路径
     * @return 前缀字符串
     */
    private String stemOf(Path path) {
        String s = path.toString();
        int dot = s.lastIndexOf('.');
        return dot > 0 ? s.substring(0, dot) : s;
    }
}
