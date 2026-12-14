package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;

/**
 * 方案共享实体（emg_scheme_share）。
 *  *
 *  * <p>依据：V1.0 §5.7 代码 5-5 与业务方案表 6-16。共享指向<b>具体版本</b>而不是方案：
 *  * 「共享给单位 A」之后方案又归档了新版本，若共享指向方案，单位 A 会突然看到新内容，
 *  * 与「撤销后立即不可见」的可控预期冲突（§5.6 关键规则）。</p>
 *  *
 *  * <p>撤销用 revoked + revoke_time 而不是删除行：审计要能回答「曾经共享给谁、何时撤销」。</p>
 *
 * @author 项目实施组
 */
public class EmgSchemeShare {

    /** 共享主键 */
    private Long shareId;
    /** 方案 ID */
    private Long schemeId;
    /** 共享的具体版本 ID */
    private Long versionId;
    /** 目标类型 DEPT/ROLE/USER */
    private String targetType;
    /** 目标对象 ID */
    private Long targetId;
    /** 权限，固定 READ */
    private String perm;
    /** 共享人 */
    private Long sharedBy;
    /** 共享时间 */
    private OffsetDateTime shareTime;
    /** 到期时间，可空 */
    private OffsetDateTime expireAt;
    /** 是否已撤销 */
    private Boolean revoked;
    /** 撤销时间 */
    private OffsetDateTime revokeTime;

    public Long getShareId() { return shareId; }
    public void setShareId(Long shareId) { this.shareId = shareId; }
    public Long getSchemeId() { return schemeId; }
    public void setSchemeId(Long schemeId) { this.schemeId = schemeId; }
    public Long getVersionId() { return versionId; }
    public void setVersionId(Long versionId) { this.versionId = versionId; }
    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) { this.targetType = targetType; }
    public Long getTargetId() { return targetId; }
    public void setTargetId(Long targetId) { this.targetId = targetId; }
    public String getPerm() { return perm; }
    public void setPerm(String perm) { this.perm = perm; }
    public Long getSharedBy() { return sharedBy; }
    public void setSharedBy(Long sharedBy) { this.sharedBy = sharedBy; }
    public OffsetDateTime getShareTime() { return shareTime; }
    public void setShareTime(OffsetDateTime shareTime) { this.shareTime = shareTime; }
    public OffsetDateTime getExpireAt() { return expireAt; }
    public void setExpireAt(OffsetDateTime expireAt) { this.expireAt = expireAt; }
    public Boolean getRevoked() { return revoked; }
    public void setRevoked(Boolean revoked) { this.revoked = revoked; }
    public OffsetDateTime getRevokeTime() { return revokeTime; }
    public void setRevokeTime(OffsetDateTime revokeTime) { this.revokeTime = revokeTime; }
}
