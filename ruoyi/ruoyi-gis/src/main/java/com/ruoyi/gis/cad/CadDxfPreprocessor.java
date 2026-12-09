package com.ruoyi.gis.cad;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.spatial.EncodingDetector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DXF 编码预处理。
 *
 * <p>依据：详细设计 §8.4（CAD 图纸配准流程）。CAD 上图的第一个坑与 SHP 同源：
 * <b>DXF 是纯文本格式，编码由 {@code $DWGCODEPAGE} 声明</b>，
 * 而 GDAL 的 DXF 驱动：</p>
 * <ul>
 *   <li>声明 {@code ANSI_936} 时按 GBK 正确解码（实测通过）；</li>
 *   <li><b>无声明时按 ISO-8859-1 解码</b>，GBK 中文变乱码（实测：管线 → ¹ÜÏß）；</li>
 *   <li>且驱动<b>不支持 {@code -oo ENCODING=}</b> 选项，无法在读取时覆盖。</li>
 * </ul>
 *
 * <p>处置：预处理阶段判定编码；若为 GBK 且未声明代码页，则在 HEADER 段注入
 * {@code $DWGCODEPAGE = ANSI_936}，写临时副本供 GDAL 读取。源文件不改动。</p>
 *
 * <p>判定顺序：显式声明（可直接读取）→ 无 BOM 的 UTF-8 校验 → 启发式（与 DBF 同算法）。</p>
 *
 * @author 项目实施组
 */
@Component
public class CadDxfPreprocessor {

    private static final Logger log = LoggerFactory.getLogger(CadDxfPreprocessor.class);

    /** DXF 代码页变量名 */
    private static final Pattern CODEPAGE = Pattern.compile(
            "\\$DWGCODEPAGE\\s*\r?\n\\s*3\\s*\r?\n\\s*(\\S+)");

    /** 采样上限：DXF 头部之后取前 256KB 覆盖实体段 */
    private static final int SAMPLE_LIMIT = 256 * 1024;

    /** GBK 对应 ANSI 代码页号 */
    private static final String ANSI_936 = "ANSI_936";

    /**
     * 预处理结果，需 close 清理临时文件。
     */
    public static class Prepared implements AutoCloseable {
        private final Path path;
        private final Charset encoding;
        private final boolean rewritten;
        private final String declaredCodepage;

        Prepared(Path path, Charset encoding, boolean rewritten, String declaredCodepage) {
            this.path = path;
            this.encoding = encoding;
            this.rewritten = rewritten;
            this.declaredCodepage = declaredCodepage;
        }

        /** 供 GDAL 读取的 DXF 路径 */
        public Path getPath() {
            return path;
        }

        public Charset getEncoding() {
            return encoding;
        }

        /** 是否改写了文件（注入代码页） */
        public boolean isRewritten() {
            return rewritten;
        }

        /** DXF 原声明的代码页，未声明返回 null */
        public String getDeclaredCodepage() {
            return declaredCodepage;
        }

        @Override
        public void close() {
            if (rewritten && path != null) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    log.warn("清理 DXF 临时文件失败：{}", e.getMessage());
                }
            }
        }
    }

    /**
     * 预处理 DXF：必要时注入 {@code $DWGCODEPAGE}。
     *
     * @param dxfPath DXF 源路径
     * @return 处理结果（必须 close）
     */
    public Prepared prepare(Path dxfPath) {
        byte[] raw;
        try {
            raw = Files.readAllBytes(dxfPath);
        } catch (IOException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_PARSE_FAILED,
                    "读取 DXF 失败：" + e.getMessage(), e);
        }
        if (raw.length == 0) {
            throw new GisBizException(GisErrorCode.SPATIAL_PARSE_FAILED, "DXF 文件为空");
        }

        // 1) 已是 UTF-8（带 BOM 或严格可解）→ 直接读，不改写
        Charset utf8 = StandardCharsets.UTF_8;
        if (isValidUtf8(raw)) {
            return new Prepared(dxfPath, utf8, false, declaredCodepage(raw, utf8));
        }

        // 2) 启发式判定 GBK / UTF-8（与 DBF 同一算法）
        Charset guessed = new EncodingDetector().heuristic(sampleOf(raw));
        String declared = declaredCodepage(raw, Charset.forName("ISO-8859-1"));
        if (declared != null && declared.toUpperCase().contains("936")) {
            // 已声明 GBK 且内容非 UTF-8：GDAL 能正确处理，不需要改写
            return new Prepared(dxfPath, Charset.forName("GBK"), false, declared);
        }
        if (guessed.equals(utf8)) {
            return new Prepared(dxfPath, utf8, false, declared);
        }

        // 3) 判定为 GBK 且未正确声明 → 注入 $DWGCODEPAGE 后写临时副本
        log.info("DXF 未声明/错误声明代码页（{}），判定为 GBK，注入 ANSI_936 后读取",
                declared == null ? "无" : declared);
        Path temp = writeWithCodepage(raw);
        return new Prepared(temp, Charset.forName("GBK"), true, declared);
    }

    /**
     * 注入 {@code $DWGCODEPAGE} 并写临时文件。
     *
     * @param raw 原始字节
     * @return 临时文件路径
     */
    private Path writeWithCodepage(byte[] raw) {
        String content = new String(raw, Charset.forName("GBK"));
        String injected = injectCodepage(content);
        try {
            Path temp = Files.createTempFile("cad-", ".dxf");
            Files.write(temp, injected.getBytes(StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.TRUNCATE_EXISTING);
            return temp;
        } catch (IOException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_PARSE_FAILED,
                    "生成 DXF 临时文件失败：" + e.getMessage(), e);
        }
    }

    /**
     * 在 HEADER 段插入 {@code $DWGCODEPAGE}，必要时先补 HEADER 段。
     *
     * <p>DXF 结构是成对的「组码 + 值」行。插入时必须保持这个结构，
     * 否则 GDAL 解析会失败。</p>
     *
     * @param content DXF 文本
     * @return 注入后的文本
     */
    String injectCodepage(String content) {
        String pair = "9\n$DWGCODEPAGE\n3\n" + ANSI_936 + "\n";
        if (content.contains("$DWGCODEPAGE")) {
            // 已有声明但值不正确：替换值行
            return CODEPAGE.matcher(content).replaceFirst("\\$DWGCODEPAGE\\n3\\n" + ANSI_936);
        }
        int headerIdx = content.indexOf("\nHEADER\n");
        if (headerIdx >= 0) {
            // HEADER 段存在：在其首个变量对之前插入
            int insertAt = headerIdx + "\nHEADER\n".length();
            return content.substring(0, insertAt) + pair + content.substring(insertAt);
        }
        // 无 HEADER 段：在最前面补一个完整 HEADER
        String header = "0\nSECTION\n2\nHEADER\n" + pair + "0\nENDSEC\n";
        return header + content;
    }

    /**
     * 读取 DXF 声明的代码页。
     *
     * @param raw   原始字节
     * @param cs    按该编码解码
     * @return 代码页字符串；未声明返回 null
     */
    private String declaredCodepage(byte[] raw, Charset cs) {
        String head = new String(raw, 0, Math.min(raw.length, 8192), cs);
        Matcher m = CODEPAGE.matcher(head);
        return m.find() ? m.group(1) : null;
    }

    /**
     * 判断字节是否为合法 UTF-8。
     *
     * @param raw 字节
     * @return true 表示可解码
     */
    private boolean isValidUtf8(byte[] raw) {
        try {
            java.nio.charset.CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT);
            decoder.decode(java.nio.ByteBuffer.wrap(raw));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 取用于启发式判定的样本（跳过文件头，优先取实体区）。
     *
     * @param raw 字节
     * @return 样本
     */
    private byte[] sampleOf(byte[] raw) {
        int from = Math.min(raw.length, 2048);
        int to = Math.min(raw.length, from + SAMPLE_LIMIT);
        if (to <= from) {
            return raw;
        }
        byte[] s = new byte[to - from];
        System.arraycopy(raw, from, s, 0, s.length);
        return s;
    }
}
