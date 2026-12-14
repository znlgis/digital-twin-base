package com.ruoyi.emg.domain.vo;

import java.time.OffsetDateTime;

/**
 * 共享记录出参（E706/E707）。
 *
 * @param shareId    共享 ID
 * @param schemeId   方案 ID
 * @param versionId  版本 ID
 * @param versionNo  版本号
 * @param targetType 目标类型
 * @param targetId   目标 ID
 * @param perm       权限（固定 READ）
 * @param sharedBy   共享人
 * @param shareTime  共享时间
 * @param expireAt   到期时间，可空
 * @param revoked    是否已撤销
 * @param revokeTime 撤销时间，可空
 * @author 项目实施组
 */
public record EmgSchemeShareVo(Long shareId, Long schemeId, Long versionId, Integer versionNo,
                               String targetType, Long targetId, String perm, Long sharedBy,
                               OffsetDateTime shareTime, OffsetDateTime expireAt, Boolean revoked,
                               OffsetDateTime revokeTime) {
}
