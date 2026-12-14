package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;

/**
 * 房间表实体（emg_room）。
 *
 * <p>依据：V1.0 §5.3 代码 5-1。字段与表列一一对应，命名用驼峰，由 MyBatis 的
 * 下划线转换规则映射；不在实体上放业务方法——实体是数据载体，业务规则在 service 与
 * {@code EmgRoomStatus} 这类枚举里，否则同一个字段会在两处被判定，改一处必漏一处。</p>
 *
 * <p><b>为什么 mapView 用 String 而不是 Map</b>：jsonb 列在 PG 驱动上可直接以字符串读写，
 * 换成 Map 需要额外注册 TypeHandler；而业务只做「原样存取」，不解析内部结构，
 * 用 String 既不丢精度也避免在不同 Jackson 版本间来回转换。
 * 解析交给需要字段的调用方（如前端）自行处理。</p>
 *
 * <p><b>为什么不叫 deleted 之外再加 archive 标记</b>：归档是 status 的一档（ARCHIVED），
 * 再加一个布尔会形成双事实源，状态机与查询条件必然对不齐。</p>
 *
 * @author 项目实施组
 */
public class EmgRoom {

    /** 房间主键 */
    private Long roomId;
    /** 对外房间号 */
    private String roomNo;
    /** 事件名称 */
    private String eventName;
    /** 事件类型编码 */
    private String eventType;
    /** 口令哈希，无口令时为空 */
    private String passwordHash;
    /** 口令盐值，无口令时为空 */
    private String passwordSalt;
    /** 到期时间 */
    private OffsetDateTime expireAt;
    /** 房间状态，取 {@code EmgRoomStatus} 名称 */
    private String status;
    /** 事件标绘模板 ID，可空 */
    private Long templateId;
    /** 初始视图 JSON，可空 */
    private String mapView;
    /** 成员上限 */
    private Integer maxMembers;
    /** 房主用户 ID */
    private Long ownerId;
    /** 房主部门 ID，可空 */
    private Long deptId;
    /** 创建人登录名 */
    private String createBy;
    /** 创建时间 */
    private OffsetDateTime createTime;
    /** 最后修改时间 */
    private OffsetDateTime updateTime;
    /** 逻辑删除标记 */
    private Boolean deleted;

    public Long getRoomId() { return roomId; }
    public void setRoomId(Long roomId) { this.roomId = roomId; }
    public String getRoomNo() { return roomNo; }
    public void setRoomNo(String roomNo) { this.roomNo = roomNo; }
    public String getEventName() { return eventName; }
    public void setEventName(String eventName) { this.eventName = eventName; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getPasswordSalt() { return passwordSalt; }
    public void setPasswordSalt(String passwordSalt) { this.passwordSalt = passwordSalt; }
    public OffsetDateTime getExpireAt() { return expireAt; }
    public void setExpireAt(OffsetDateTime expireAt) { this.expireAt = expireAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getTemplateId() { return templateId; }
    public void setTemplateId(Long templateId) { this.templateId = templateId; }
    public String getMapView() { return mapView; }
    public void setMapView(String mapView) { this.mapView = mapView; }
    public Integer getMaxMembers() { return maxMembers; }
    public void setMaxMembers(Integer maxMembers) { this.maxMembers = maxMembers; }
    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
    public Long getDeptId() { return deptId; }
    public void setDeptId(Long deptId) { this.deptId = deptId; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public OffsetDateTime getCreateTime() { return createTime; }
    public void setCreateTime(OffsetDateTime createTime) { this.createTime = createTime; }
    public OffsetDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(OffsetDateTime updateTime) { this.updateTime = updateTime; }
    public Boolean getDeleted() { return deleted; }
    public void setDeleted(Boolean deleted) { this.deleted = deleted; }
}
