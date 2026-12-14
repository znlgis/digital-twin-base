package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;

/**
 * 房间邀请表实体（emg_room_invite）。
 *
 * <p>依据：V1.0 §5.3 代码 5-1。token 一次性：接受后置 ACCEPTED，不做物理删除，
 * 否则「令牌被谁用过」在审计上不可追溯。</p>
 *
 * @author 项目实施组
 */
public class EmgRoomInvite {

    /** 邀请主键 */
    private Long inviteId;
    /** 房间 ID */
    private Long roomId;
    /** 邀请对象类型：USER/DEPT/ROLE */
    private String targetType;
    /** 邀请对象 ID */
    private Long targetId;
    /** 邀请令牌 */
    private String token;
    /** 令牌到期时间 */
    private OffsetDateTime expireAt;
    /** 邀请状态 */
    private String status;
    /** 创建时间 */
    private OffsetDateTime createTime;

    public Long getInviteId() { return inviteId; }
    public void setInviteId(Long inviteId) { this.inviteId = inviteId; }
    public Long getRoomId() { return roomId; }
    public void setRoomId(Long roomId) { this.roomId = roomId; }
    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) { this.targetType = targetType; }
    public Long getTargetId() { return targetId; }
    public void setTargetId(Long targetId) { this.targetId = targetId; }
    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }
    public OffsetDateTime getExpireAt() { return expireAt; }
    public void setExpireAt(OffsetDateTime expireAt) { this.expireAt = expireAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getCreateTime() { return createTime; }
    public void setCreateTime(OffsetDateTime createTime) { this.createTime = createTime; }
}
