package com.ruoyi.emg.domain.dto;

import java.time.OffsetDateTime;

/**
 * 方案共享入参（E706）。
 *
 * <p>versionNo 可空：空表示共享当前版本。业务方案 §5.6 要求「共享必须指定具体版本」，
 * 因此服务层在入参为空时解析成「当前版本号」并落库为具体 version_id，
 * 而不是把共享挂在方案上——后者会让「共享后又归档新版本」产生歧义。</p>
 *
 * @param versionNo  版本号，可空（默认当前版本）
 * @param targetType DEPT/ROLE/USER
 * @param targetId   目标对象 ID
 * @param expireAt   到期时间，可空（不限期）
 * @author 项目实施组
 */
public record EmgSchemeShareDto(Integer versionNo, String targetType, Long targetId,
                                OffsetDateTime expireAt) {
}
