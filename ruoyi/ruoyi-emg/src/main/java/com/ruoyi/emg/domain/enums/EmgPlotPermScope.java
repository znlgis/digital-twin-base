package com.ruoyi.emg.domain.enums;

import java.util.Optional;

/**
 * 图形权限作用域（与 DDL 的 ck_emg_plot_scope 逐字一致）。
 *
 * <p>依据：详设 V1.0 §4.1 表 4-1「PUBLIC、DEPT、CUSTOM 三档」与 §5.5 表 5-6。
 * 单独建枚举是为了在写入口就把非法值挡在库外：库内 CHECK 约束报的是 SQL 错误，
 * 到接口层只能翻译成 6102（请求体错误），而业务要的是 6101 并指出字段名。</p>
 *
 * @author 项目实施组
 */
public enum EmgPlotPermScope {

    /** 全房间可见 */
    PUBLIC,

    /** 部门可见：按 emg_plot_perm 的 DEPT 授权判定 */
    DEPT,

    /** 逐条授权：按 emg_plot_perm 的 USER/DEPT 授权判定 */
    CUSTOM;

    /**
     * 按库内字符串解析。
     *
     * @param code 库内取值或接口入参
     * @return 解析结果；null 或未知返回 {@link Optional#empty()}
     */
    public static Optional<EmgPlotPermScope> fromCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        String normalized = code.trim().toUpperCase(java.util.Locale.ROOT);
        for (EmgPlotPermScope value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
