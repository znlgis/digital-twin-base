package com.ruoyi.emg.domain.enums;

import java.util.Optional;

/**
 * 卡片字段取值来源（三类）。
 *
 * <p>依据：详设 §4.4 表 4-5。三类的差异不只是「从哪取」，还包括失败口径：
 * static 永远不会失败；geom 取不到时显示占位符；api 是只读接口调用，
 * 有 2 秒超时与「超时降级占位符」的约定（§4.4 末段）。把来源写成枚举，
 * 渲染实现就能用 switch 穷举三分支，新增来源时编译器会提醒。</p>
 *
 * @author 项目实施组
 */
public enum EmgCardFieldSource {

    /** 静态文本：取字段的 value 原样展示 */
    STATIC,

    /** 只读接口：按 apiPath 取值，超时降级为占位符 */
    API,

    /** 几何/图形属性：按 pathExpr 从图形属性或样式取值 */
    GEOM;

    /**
     * 解析字段来源。
     *
     * @param code 取值
     * @return 解析结果；null 或未知返回空
     */
    public static Optional<EmgCardFieldSource> fromCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        String normalized = code.trim().toUpperCase(java.util.Locale.ROOT);
        for (EmgCardFieldSource value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
