package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;

/**
 * 房间成员表实体（emg_room_member）。
 *
 * <p>依据：V1.0 §5.3 代码 5-1。user_name / dept_name 是快照字段：成员面板一次要渲染 50 个席位，
 * 若每次都回平台库 join 用户与部门，会把跨库查询带进实时通道的读路径。</p>
 *
 * @author 项目实施组
 */
public class EmgRoomMember {

    /** 成员主键 */
    private Long memberId;
    /** 房间 ID */
    private Long roomId;
    /** 用户 ID */
    private Long userId;
    /** 用户姓名快照 */
    private String userName;
    /** 部门 ID 快照 */
    private Long deptId;
    /** 部门名称快照 */
    private String deptName;
    /** 席位权限，取 {@code EmgMemberPerm} 名称 */
    private String perm;
    /** 在线标记（冷备，权威在线态在 Redis） */
    private Boolean online;
    /** 加入时间 */
    private OffsetDateTime joinTime;
    /** 最后活跃时间 */
    private OffsetDateTime lastActiveTime;
    /** 成员状态，取 {@code EmgMemberStatus} 名称 */
    private String status;

    public Long getMemberId() { return memberId; }
    public void setMemberId(Long memberId) { this.memberId = memberId; }
    public Long getRoomId() { return roomId; }
    public void setRoomId(Long roomId) { this.roomId = roomId; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
    public Long getDeptId() { return deptId; }
    public void setDeptId(Long deptId) { this.deptId = deptId; }
    public String getDeptName() { return deptName; }
    public void setDeptName(String deptName) { this.deptName = deptName; }
    public String getPerm() { return perm; }
    public void setPerm(String perm) { this.perm = perm; }
    public Boolean getOnline() { return online; }
    public void setOnline(Boolean online) { this.online = online; }
    public OffsetDateTime getJoinTime() { return joinTime; }
    public void setJoinTime(OffsetDateTime joinTime) { this.joinTime = joinTime; }
    public OffsetDateTime getLastActiveTime() { return lastActiveTime; }
    public void setLastActiveTime(OffsetDateTime lastActiveTime) { this.lastActiveTime = lastActiveTime; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
