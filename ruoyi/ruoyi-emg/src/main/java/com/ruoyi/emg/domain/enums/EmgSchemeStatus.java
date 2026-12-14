package com.ruoyi.emg.domain.enums;

import java.util.Optional;

/**
 * 方案状态（四档）与操作白名单。
 *
 * <p>依据：业务方案 §5.6 表 5-8「方案状态与操作白名单」。白名单写进枚举而不是散落在
 * service 的 if 里，原因是这张表的判定被四个接口共用（发布/共享/删除/编辑），
 * 任何一处漏判都会出现「已共享方案被直接删除」这类不可逆错误。</p>
 *
 * <p><b>ARCHIVED 为什么仍可查看与恢复</b>：归档态是「冻结存档」，业务方案明确
 * 「恢复为新版本」是它唯一允许的写操作；已归档版本本身不可变（§5.6 关键规则），
 * 所以「编辑」在 ARCHIVED 下直接返回 6026。</p>
 *
 * @author 项目实施组
 */
public enum EmgSchemeStatus {

    /** 草稿：可归档新版本、发布、删除、导出；不可共享 */
    DRAFT,

    /** 已发布：可共享、归档新版本、导出、物化；直接删除须先撤销全部共享 */
    PUBLISHED,

    /** 已共享：可归档新版本、撤销共享、导出；不可删除、不可改元数据 */
    SHARED,

    /** 已归档：可查看、导出、恢复为新版本；不可编辑、不可共享 */
    ARCHIVED;

    /**
     * 是否允许发布。
     *
     * @return 允许返回 true
     */
    public boolean canPublish() {
        return this == DRAFT || this == PUBLISHED || this == SHARED;
    }

    /**
     * 是否允许共享。
     *
     * @return 允许返回 true
     */
    public boolean canShare() {
        return this == PUBLISHED || this == SHARED;
    }

    /**
     * 是否允许归档新版本。
     *
     * @return 允许返回 true
     */
    public boolean canArchive() {
        return this != ARCHIVED;
    }

    /**
     * 是否允许编辑元数据（名称、描述、区划）。
     *
     * @return 允许返回 true
     */
    public boolean canEditMeta() {
        return this == DRAFT || this == PUBLISHED;
    }

    /**
     * 是否允许恢复为新版本。
     *
     * @return 允许返回 true
     */
    public boolean canRestore() {
        return this != SHARED;
    }

    /**
     * 解析状态。
     *
     * @param code 库内取值
     * @return 解析结果；null 或未知返回空（未知状态按不可操作处理）
     */
    public static Optional<EmgSchemeStatus> fromCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        String normalized = code.trim().toUpperCase(java.util.Locale.ROOT);
        for (EmgSchemeStatus value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
