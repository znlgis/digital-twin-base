package com.ruoyi.emg.library;

import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 图标内容安全与格式校验（E503/E507 的上传前置）。
 *
 * <p>依据：详设 §6.7 表 6-12「上传校验：格式（仅 SVG/PNG）、体积、SVG 内容安全（禁 script/onload 等，
 * 不合格返回 6107）」与业务方案 §5.8「PNG 不超过 512×512 与 200KB」。</p>
 *
 * <h3>为什么不把校验写在 service 的 if 里</h3>
 * <p>上传、批量导入、更新三个入口都会用到同一组规则；散开写必然出现「上传拦住了、
 * 导入没拦住」的绕过路径。抽成组件后只有一个实现，且有单测直接打这个类。</p>
 *
 * <h3>为什么用黑名单而不是白名单</h3>
 * <p>SVG 的元素集合太大（数百个元素），白名单会让合法图标被误拒；
 * 黑名单列的是<b>能执行脚本或外联加载</b>的少数构造：script 元素、事件属性、
 * javascript: 协议、foreignObject/iframe（可嵌入 HTML）、DOCTYPE/ENTITY（XXE 与实体展开）。
 * 这些构造在标绘图标里没有任何正当用途，拒绝的误伤率接近零。</p>
 *
 * <p><b>尺寸上限为什么不与位图相同</b>：PNG 有明确的 512×512/200KB 业务约束（§5.8），
 * SVG 是文本、体积与视觉尺寸无关，取 512KB 文本上限只为防止把整份 CSS 塞进来。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgIconContentGuard {

    /** PNG 文件头：8 字节魔数 */
    private static final byte[] PNG_MAGIC = new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};

    /** 位图体积上限（业务方案 §5.8：200KB） */
    private static final long MAX_PNG_BYTES = 200 * 1024L;

    /** 位图单边上限（§5.8：512×512） */
    private static final int MAX_PNG_EDGE = 512;

    /** 矢量文本体积上限 */
    private final long maxSvgBytes;

    /**
     * 构造校验器。
     *
     * @param maxSvgBytes SVG 文本上限（字节），默认 512KB
     */
    public EmgIconContentGuard(@Value("${emg.icon.max-svg-bytes:524288}") long maxSvgBytes) {
        this.maxSvgBytes = maxSvgBytes;
    }

    /**
     * 判断上传内容是否为 SVG 文本。
     *
     * <p>判据是「首个非空白字节是 &lt;」：PNG 是二进制魔数（0x89 开头），
     * 两者不会混淆。用扩展名判断不安全——同一份恶意内容把 .svg 改成 .png 就绕过了。</p>
     *
     * @param content 文件内容
     * @return SVG 返回 true；PNG 或未知返回 false
     */
    public boolean looksLikeSvg(byte[] content) {
        if (content == null || content.length == 0) {
            return false;
        }
        for (byte b : content) {
            char c = (char) (b & 0xFF);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t' || (b & 0xFF) == 0xEF || (b & 0xFF) == 0xBB
                    || (b & 0xFF) == 0xBF) {
                continue;
            }
            return c == '<';
        }
        return false;
    }

    /**
     * 判断内容是否为 PNG。
     *
     * @param content 文件内容
     * @return 是 PNG 返回 true
     */
    public boolean looksLikePng(byte[] content) {
        if (content == null || content.length < PNG_MAGIC.length) {
            return false;
        }
        for (int i = 0; i < PNG_MAGIC.length; i++) {
            if (content[i] != PNG_MAGIC[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * 校验并返回 SVG 文本。
     *
     * @param content SVG 文件字节
     * @return UTF-8 文本
     * @throws EmgBizException 体积超限或内容不安全抛 6107（含具体命中项）
     */
    public String validateSvg(byte[] content) {
        if (content == null || content.length == 0) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "SVG 内容为空");
        }
        if (content.length > maxSvgBytes) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_CONTENT_UNSAFE,
                    "SVG 文本超过 " + maxSvgBytes + " 字节");
        }
        String text = new String(content, StandardCharsets.UTF_8);
        String lower = text.toLowerCase(Locale.ROOT);
        if (!lower.contains("<svg")) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "不是合法的 SVG：缺少 svg 根元素");
        }
        String[] forbidden = {"<script", "<foreignobject", "<iframe", "<!entity", "<!doctype",
            "javascript:", "<embed", "<object"};
        for (String token : forbidden) {
            if (lower.contains(token)) {
                throw new EmgBizException(EmgErrorCode.TRANSPORT_CONTENT_UNSAFE,
                        "SVG 含禁止构造：" + token);
            }
        }
        // 事件属性（onload/onclick/onmouseover ...）：用状态机扫「空白 + on + 字母 + =」，
        // 不用正则是为了让命中项可读（回显具体属性名，便于前端提示）且不受正则回溯影响。
        if (hasEventHandler(lower)) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_CONTENT_UNSAFE, "SVG 含事件属性（on*）");
        }
        return text;
    }

    /**
     * 校验 PNG 并解析尺寸。
     *
     * @param content PNG 字节
     * @return {width, height}
     * @throws EmgBizException 格式、体积或尺寸不合规抛 6106
     */
    public int[] validatePng(byte[] content) {
        if (!looksLikePng(content)) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "不是合法的 PNG 文件");
        }
        if (content.length > MAX_PNG_BYTES) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID,
                    "PNG 不得超过 " + MAX_PNG_BYTES + " 字节");
        }
        if (content.length < 24) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "PNG 文件头不完整");
        }
        // IHDR 是 PNG 的第一个块：长度(4)+类型(4)+宽(4)+高(4)，宽高在偏移 16 与 20
        int width = readInt(content, 16);
        int height = readInt(content, 20);
        if (width <= 0 || height <= 0) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "PNG 尺寸非法");
        }
        if (width > MAX_PNG_EDGE || height > MAX_PNG_EDGE) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID,
                    "PNG 尺寸不得超过 " + MAX_PNG_EDGE + "×" + MAX_PNG_EDGE);
        }
        return new int[] {width, height};
    }

    /**
     * 校验 MIME 类型是否为受支持的两类之一。
     *
     * @param contentType 请求声明的 MIME，可空
     * @return 归一后的 MIME（image/svg+xml 或 image/png）
     * @throws EmgBizException 不支持的类型抛 6106
     */
    public String normalizeContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "缺少文件类型");
        }
        String normalized = contentType.trim().toLowerCase(Locale.ROOT);
        int semicolon = normalized.indexOf(';');
        if (semicolon >= 0) {
            normalized = normalized.substring(0, semicolon).trim();
        }
        if ("image/svg+xml".equals(normalized) || "image/png".equals(normalized)) {
            return normalized;
        }
        throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "仅支持 SVG 与 PNG，实际为 " + normalized);
    }

    /**
     * 校验字符串中是否出现事件属性。
     *
     * @param lower 已转小写的 SVG 文本
     * @return 命中返回 true
     */
    private boolean hasEventHandler(String lower) {
        for (int i = 0; i < lower.length() - 3; i++) {
            char c = lower.charAt(i);
            boolean boundary = c == ' ' || c == '\n' || c == '\r' || c == '\t' || c == '"' || c == '\'';
            if (!boundary) {
                continue;
            }
            int j = i + 1;
            if (j + 2 >= lower.length() || lower.charAt(j) != 'o' || lower.charAt(j + 1) != 'n') {
                continue;
            }
            int k = j + 2;
            if (!Character.isLetter(lower.charAt(k))) {
                continue;
            }
            while (k < lower.length() && (Character.isLetterOrDigit(lower.charAt(k)) || lower.charAt(k) == '_')) {
                k++;
            }
            while (k < lower.length() && (lower.charAt(k) == ' ' || lower.charAt(k) == '\t')) {
                k++;
            }
            if (k < lower.length() && lower.charAt(k) == '=') {
                return true;
            }
        }
        return false;
    }

    /**
     * 读取大端 32 位整数。
     *
     * @param data   字节数组
     * @param offset 起始偏移
     * @return 整数值
     */
    private int readInt(byte[] data, int offset) {
        return ((data[offset] & 0xFF) << 24) | ((data[offset + 1] & 0xFF) << 16)
                | ((data[offset + 2] & 0xFF) << 8) | (data[offset + 3] & 0xFF);
    }
}
