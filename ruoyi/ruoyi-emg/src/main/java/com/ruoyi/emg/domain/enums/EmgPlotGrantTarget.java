package com.ruoyi.emg.domain.enums;

import java.util.Optional;

/**
 * 图形级授权的对象类型（与 DDL 的 ck_emg_plot_perm_target 逐字一致）。
 *
 * <p>依据：详设 V1.0 §5.5 表 5-7「授权对象：用户、部门、角色，三者可混合，取并集」。
 * 枚举值与 DDL 的检查约束一一对应，接口层解析失败直接回 6101，
 * 避免把非法字符串带到库内由 CHECK 约束兜底（那样错误码会退化成 6102）。</p>
 *
 * @author 项目实施组
 */
public enum EmgPlotGrantTarget {

    /** 用户 */
    USER,

    /** 部门 */
    DEPT,

    /** 角色（本期只存不算，见 {@code EmgPlotPerm} 类注释） */
    ROLE;

    /**
     * 按库内字符串解析。
     *
     * @param code 库内取值或接口入参
     * @return 解析结果；null 或未知返回 {@link Optional#empty()}
     */
    public static Optional<EmgPlotGrantTarget> fromCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        String normalized = code.trim().toUpperCase(java.util.Locale.ROOT);
        for (EmgPlotGrantTarget value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
