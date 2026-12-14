package com.ruoyi.emg.domain.enums;

import java.util.Optional;

/**
 * 成员席位权限（三档）。
 *
 * <p>依据：V1.0 §14.2 的 emg_perm 字典（VIEW 仅查看、PLOT 可标绘、EDIT 可编辑含权限管理）。
 * 用序数而不是字符串比较来判权：权限是单调的，写成 {@code atLeast} 之后所有调用点
 * 都不会再出现「漏判一档」的写法，也便于将来在 VIEW 与 PLOT 之间插入新档。</p>
 *
 * @author 项目实施组
 */
public enum EmgMemberPerm {

    /** 只读：可看房间与图形，不能标绘、不能管理成员 */
    VIEW(0, "仅查看"),

    /** 可标绘：可增删改图形，不能改成员权限 */
    PLOT(1, "可标绘"),

    /** 可编辑：含权限管理、关闭房间等房主级操作 */
    EDIT(2, "可编辑");

    private final int rank;
    private final String label;

    EmgMemberPerm(int rank, String label) {
        this.rank = rank;
        this.label = label;
    }

    /**
     * 返回权限档位序数，数值越大权限越高。
     *
     * @return 0/1/2
     */
    public int getRank() {
        return rank;
    }

    /**
     * 返回中文展示名。
     *
     * @return 如「可标绘」
     */
    public String getLabel() {
        return label;
    }

    /**
     * 判定当前权限是否不低于所需权限。
     *
     * @param required 所需权限，null 视为不需要权限
     * @return 满足返回 true
     */
    public boolean atLeast(EmgMemberPerm required) {
        return required == null || this.rank >= required.rank;
    }

    /**
     * 按库内字符串解析权限档。
     *
     * @param code 库内取值
     * @return 解析结果；null 或未知取值返回 {@link Optional#empty()}
     */
    public static Optional<EmgMemberPerm> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        String normalized = code.trim().toUpperCase(java.util.Locale.ROOT);
        for (EmgMemberPerm value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
