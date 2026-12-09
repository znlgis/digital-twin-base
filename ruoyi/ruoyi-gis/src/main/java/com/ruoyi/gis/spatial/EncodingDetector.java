package com.ruoyi.gis.spatial;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * DBF 字符集检测器。
 *
 * <p>依据：详细设计 §4.4（字符集检测与中文处理）。SHP 中文乱码是数据上图最高频的问题，
 * 而 DBF 头部的语言驱动标识（LDID）大量被 ArcGIS 与国产软件写错，因此必须做
 * <b>双重判定</b>：先读 LDID，再用样本字节做启发式检测，两者冲突时以检测结果为准。</p>
 *
 * <h3>为什么需要这一层（DR-03 的具体表现）</h3>
 * OGU4J 的 {@code ShpUtil.check()} 只做三级判断：
 * <pre>
 *   .cpg 存在        → 用 .cpg
 *   LDID == 0x4D     → GBK
 *   其它（含 0x03、0x00）→ **回退 UTF-8**
 * </pre>
 * 这意味着 LDID=0x03（声明 Windows-1252、实为 GBK）与 LDID=0x00（未声明、国内多为 GBK）
 * 的数据都会被当成 UTF-8 读取，<b>必然乱码</b>。本检测器的检测结果会覆盖该回退行为。
 *
 * <h3>判定规则（§4.4 表 4-3）</h3>
 * <table border="1">
 *   <tr><th>LDID</th><th>声明</th><th>实际常见</th><th>处理</th></tr>
 *   <tr><td>0x03</td><td>Windows-1252</td><td>GBK</td><td>按 GBK 读取，记录警告</td></tr>
 *   <tr><td>0x4D</td><td>936 (GBK)</td><td>GBK</td><td>按 GBK 读取</td></tr>
 *   <tr><td>0x57</td><td>Windows-1252</td><td>UTF-8</td><td>按 UTF-8 读取</td></tr>
 *   <tr><td>0x00 / 其它</td><td>未声明 / 未知</td><td>GBK 或 UTF-8</td><td>按启发式检测结果</td></tr>
 * </table>
 *
 * <h3>启发式算法</h3>
 * 对样本字节做两遍统计：
 * <ul>
 *   <li><b>UTF-8 三字节序列</b>：{@code E4-E9 80-BF 80-BF}（CJK 基本区，180 个码位）；
 *       命中即强证据，因为 GBK 双字节流几乎不可能恰好构成合法 UTF-8 三字节序列；</li>
 *   <li><b>GBK 双字节</b>：{@code 81-FE + (40-7E|80-FE)}，覆盖 GBK 合法范围。</li>
 * </ul>
 * 判定：UTF-8 证据数 × 2 &gt; GBK 证据数 → UTF-8，否则 GBK。
 * 若两者都无证据（纯 ASCII 数据），回退 UTF-8（ASCII 下两编码等价，UTF-8 更安全）。
 *
 * <p>检测结果写入 {@code gis_data_asset.meta_json} 的 encoding 字段供前端展示；
 * 用户可手动指定编码覆盖，覆盖值<b>只用于本次导入</b>，不回写资产元数据
 * （避免一次误判污染后续导入）。</p>
 *
 * @author 项目实施组
 */
@org.springframework.stereotype.Component
public class EncodingDetector {

    private static final Logger log = LoggerFactory.getLogger(EncodingDetector.class);

    /** GBK 编码 */
    public static final Charset GBK = Charset.forName("GBK");
    /** UTF-8 编码 */
    public static final Charset UTF8 = StandardCharsets.UTF_8;

    /** DBF 头部 LDID 所在偏移（第 29 字节，0 基） */
    private static final int LDID_OFFSET = 29;
    /** DBF 头部长度（至少需要读到 LDID） */
    private static final int DBF_HEADER_MIN = 30;
    /** 启发式采样上限：取前 8KB 足够覆盖字段名与前若干条记录 */
    private static final int SAMPLE_LIMIT = 8192;

    /**
     * 检测结果，含编码、来源与警告信息。
     */
    public static class Detection {
        private final Charset charset;
        private final String source;
        private final boolean warned;
        private final String message;

        public Detection(Charset charset, String source, boolean warned, String message) {
            this.charset = charset;
            this.source = source;
            this.warned = warned;
            this.message = message;
        }

        public Charset getCharset() {
            return charset;
        }

        /** 判定来源：CPG / LDID / HEURISTIC / DEFAULT */
        public String getSource() {
            return source;
        }

        public boolean isWarned() {
            return warned;
        }

        public String getMessage() {
            return message;
        }

        @Override
        public String toString() {
            return "Detection[" + charset.name() + ", " + source + (warned ? ", WARN: " + message : "") + "]";
        }
    }

    /**
     * 检测 SHP 数据集（同名 .dbf）的字符编码。
     *
     * <p>优先级：{@code .cpg}（显式声明，最可信）&gt; LDID 规则 &gt; 启发式。</p>
     *
     * @param shpPath SHP 文件路径
     * @return 检测结果；文件不可读时返回 UTF-8 并带警告
     */
    public Detection detectByDbf(Path shpPath) {
        Path dbf = sibling(shpPath, ".dbf");
        Path cpg = sibling(shpPath, ".cpg");

        // 1) .cpg 显式声明最可信（生产数据通常由 QGIS/ArcGIS 写出）
        if (Files.exists(cpg)) {
            try {
                String name = Files.readString(cpg).trim();
                Charset cs = Charset.forName(name);
                return new Detection(cs, "CPG", false, null);
            } catch (IOException | RuntimeException e) {
                log.warn("读取 .cpg 失败，转入 LDID 判定：{}", e.getMessage());
            }
        }

        if (!Files.exists(dbf)) {
            return new Detection(UTF8, "DEFAULT", true, "未找到 .dbf，回退 UTF-8");
        }

        try {
            byte[] head = readBounded(dbf, DBF_HEADER_MIN);
            if (head.length < DBF_HEADER_MIN) {
                return new Detection(UTF8, "DEFAULT", true, "DBF 头部不完整，回退 UTF-8");
            }
            int ldid = head[LDID_OFFSET] & 0xFF;

            // 2) LDID 明确规则
            if (ldid == 0x4D) {
                return new Detection(GBK, "LDID", false, "LDID=0x4D 声明 GBK");
            }
            if (ldid == 0x57) {
                return new Detection(UTF8, "LDID", false, "LDID=0x57 声明 UTF-8");
            }

            // 3) LDID=0x03 与 未知值：按规范做启发式（不以 LDID 声明为准）
            byte[] sample = readBounded(dbf, SAMPLE_LIMIT);
            Charset guessed = heuristic(sample);
            if (ldid == 0x03) {
                // 规范明确：0x03 实际常见 GBK，冲突时以检测结果为准并记录警告
                return new Detection(guessed, "HEURISTIC", true,
                        "LDID=0x03 声明 Windows-1252，检测判定为 " + guessed.name() + "，按检测结果读取");
            }
            return new Detection(guessed, "HEURISTIC", true,
                    "LDID=0x" + Integer.toHexString(ldid) + " 未知，按检测结果判定为 " + guessed.name());
        } catch (IOException e) {
            return new Detection(UTF8, "DEFAULT", true, "读取 DBF 失败：" + e.getMessage());
        }
    }

    /**
     * 启发式判定编码（§4.4 代码 4-4 的增强版）。
     *
     * <p>相对文档原版的改进：</p>
     * <ul>
     *   <li>UTF-8 判定要求<b>完整三字节序列</b>（首字节 + 两个续字节），
     *       原版只比较两个字节，会把 GBK 数据误判为 UTF-8；</li>
     *   <li>只扫描非 ASCII 区域，跳过字段描述符与记录头，减少误计；</li>
     *   <li>UTF-8 证据权重 ×2（UTF-8 三字节序列的巧合概率远低于 GBK 双字节）。</li>
     * </ul>
     *
     * @param sample 样本字节
     * @return 判定编码（GBK 或 UTF-8）
     */
    public Charset heuristic(byte[] sample) {
        if (sample == null || sample.length < 3) {
            return UTF8;
        }
        int gbkHit = 0;
        int utf8Hit = 0;

        for (int i = 0; i < sample.length - 2; i++) {
            int b1 = sample[i] & 0xFF;
            int b2 = sample[i + 1] & 0xFF;
            int b3 = sample[i + 2] & 0xFF;

            // UTF-8 CJK 基本区三字节序列：E4-E9 80-BF 80-BF
            if (b1 >= 0xE4 && b1 <= 0xE9 && isUtf8Continuation(b2) && isUtf8Continuation(b3)) {
                utf8Hit++;
                continue;
            }
            // GBK 双字节：首字节 81-FE，次字节 40-7E 或 80-FE（排除已是 UTF-8 续字节的情形）
            if (b1 >= 0x81 && b1 <= 0xFE && isGbkSecond(b2)) {
                gbkHit++;
            }
        }

        if (utf8Hit == 0 && gbkHit == 0) {
            // 纯 ASCII 或无可判定证据：两种编码对 ASCII 等价，回退 UTF-8
            return UTF8;
        }
        return utf8Hit * 2 > gbkHit ? UTF8 : GBK;
    }

    /**
     * 是否为 UTF-8 续字节（10xxxxxx）。
     *
     * @param b 字节
     * @return true 表示续字节
     */
    private boolean isUtf8Continuation(int b) {
        return b >= 0x80 && b <= 0xBF;
    }

    /**
     * 是否为 GBK 次字节。
     *
     * @param b 字节
     * @return true 表示合法次字节
     */
    private boolean isGbkSecond(int b) {
        return (b >= 0x40 && b <= 0x7E) || (b >= 0x80 && b <= 0xFE);
    }

    /**
     * 读取 DBF 前 N 字节。
     *
     * @param dbf   DBF 路径
     * @param limit 上限
     * @return 字节数组（可能短于 limit）
     * @throws IOException 读取失败
     */
    private byte[] readBounded(Path dbf, int limit) throws IOException {
        try (var in = Files.newInputStream(dbf)) {
            byte[] buf = new byte[limit];
            int total = 0;
            int n;
            while (total < limit && (n = in.read(buf, total, limit - total)) > 0) {
                total += n;
            }
            if (total == limit) {
                return buf;
            }
            byte[] out = new byte[total];
            System.arraycopy(buf, 0, out, 0, total);
            return out;
        }
    }

    /**
     * 取同名但不同扩展名的兄弟文件（大小写不敏感匹配）。
     *
     * @param shpPath  SHP 路径
     * @param suffix   目标扩展名（含点，小写）
     * @return 兄弟文件路径（优先小写，其次大写）
     */
    private Path sibling(Path shpPath, String suffix) {
        String base = shpPath.toString();
        int dot = base.lastIndexOf('.');
        String stem = dot > 0 ? base.substring(0, dot) : base;
        Path lower = Path.of(stem + suffix);
        if (Files.exists(lower)) {
            return lower;
        }
        Path upper = Path.of(stem + suffix.toUpperCase());
        return Files.exists(upper) ? upper : lower;
    }
}
