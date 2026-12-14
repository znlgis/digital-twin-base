package com.ruoyi.emg.domain.enums;

import java.util.Optional;

/**
 * 图形级权限档（与 DDL 的 ck_emg_plot_perm_perm 逐字一致）。
 *
 * <p>依据：详设 V1.0 §5.5 表 5-7「授权等级：VIEW 或 EDIT，不支持无权限显式拒绝」。
 * 「不支持无权限显式拒绝」意味着撤销授权必须删除记录而不是写一档 NONE：
 * 若允许 NONE，同一目标可能同时存在「授权行」与「拒绝行」，判定就退化成需要优先级比较，
 * 而表 5-7 明确要求「取并集」，两者不能并存。因此本期撤销走删除，见
 * {@code EmgPlotServiceImpl#setPerm}。</p>
 *
 * @author 项目实施组
 */
public enum EmgPlotGrantPerm {

    /** 可看 */
    VIEW,

    /** 可改 */
    EDIT;

    /**
     * 是否可编辑。
     *
     * @return EDIT 返回 true
     */
    public boolean isEdit() {
        return this == EDIT;
    }

    /**
     * 按库内字符串解析。
     *
     * @param code 库内取值或接口入参
     * @return 解析结果；null 或未知返回 {@link Optional#empty()}
     */
    public static Optional<EmgPlotGrantPerm> fromCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        String normalized = code.trim().toUpperCase(java.util.Locale.ROOT);
        for (EmgPlotGrantPerm value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
