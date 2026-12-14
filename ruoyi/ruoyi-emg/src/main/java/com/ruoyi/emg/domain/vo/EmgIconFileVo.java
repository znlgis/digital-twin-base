package com.ruoyi.emg.domain.vo;

/**
 * 图标文件流出参（E508）。
 *
 * <p>为什么不直接返回 {@code byte[]}：文件流接口还要回 Content-Type 与文件名，
 * 三者必须一起从服务层返回——若 controller 自己再查一次图标记录取 mimeType，
 * 会出现「服务层按 SVG 返回内容、controller 按位图回 Content-Type」的错配。</p>
 *
 * @param fileName    原始文件名（用于 Content-Disposition）
 * @param contentType MIME 类型
 * @param content     文件字节
 * @author 项目实施组
 */
public record EmgIconFileVo(String fileName, String contentType, byte[] content) {
}
