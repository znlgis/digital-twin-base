package com.ruoyi.emg.domain.enums;

import java.util.Optional;

/**
 * 文本模板类型（四类）。
 *
 * <p>依据：业务方案 §5.10 表 5-16 与 §5.7。类型决定默认字号与对齐方式，
 * 因此把默认值一并放进枚举：新建模板时不传字号也能得到与设计稿一致的初值，
 * 避免前端各自写一份「标题多大」。</p>
 *
 * @author 项目实施组
 */
public enum EmgTextType {

    /** 标题：默认 24 号、居中 */
    TITLE(24, "CENTER"),

    /** 说明：默认 14 号、左对齐 */
    NOTE(14, "LEFT"),

    /** 标注：默认 12 号、左对齐 */
    LABEL(12, "LEFT"),

    /** 图名：默认 18 号、居中 */
    MAPNAME(18, "CENTER");

    private final int defaultFontSize;
    private final String defaultAlign;

    EmgTextType(int defaultFontSize, String defaultAlign) {
        this.defaultFontSize = defaultFontSize;
        this.defaultAlign = defaultAlign;
    }

    /**
     * 默认字号。
     *
     * @return 8—72 之间的整数
     */
    public int getDefaultFontSize() {
        return defaultFontSize;
    }

    /**
     * 默认对齐方式。
     *
     * @return LEFT/CENTER/RIGHT
     */
    public String getDefaultAlign() {
        return defaultAlign;
    }

    /**
     * 解析文本类型。
     *
     * @param code 取值
     * @return 解析结果；null 或未知返回空
     */
    public static Optional<EmgTextType> fromCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        String normalized = code.trim().toUpperCase(java.util.Locale.ROOT);
        for (EmgTextType value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
