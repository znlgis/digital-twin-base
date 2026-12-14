package com.ruoyi.emg.domain.enums;

import java.util.Optional;

/**
 * 方案共享目标类型（DEPT / ROLE / USER）。
 *
 * <p>依据：业务方案 §5.6 表 5-16 与详设 §5.7 代码 5-5（ck_emg_share_target）。
 * 枚举与库内检查约束逐字一致：shared 记录一旦出现库内不认识的类型，
 * 可见性判定既不能放行也不能拒绝，只能整体失败；与约束对齐后这种记录写不进来。</p>
 *
 * @author 项目实施组
 */
public enum EmgSchemeShareTarget {

    /** 部门 */
    DEPT,

    /** 角色 */
    ROLE,

    /** 用户 */
    USER;

    /**
     * 解析目标类型。
     *
     * @param code 入参取值
     * @return 解析结果；null 或未知返回空
     */
    public static Optional<EmgSchemeShareTarget> fromCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        String normalized = code.trim().toUpperCase(java.util.Locale.ROOT);
        for (EmgSchemeShareTarget value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
