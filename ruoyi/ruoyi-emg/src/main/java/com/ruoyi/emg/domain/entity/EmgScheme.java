package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;

/**
 * 方案实体（emg_scheme）。
 *  *
 *  * <p>依据：V1.0 §5.7 代码 5-5 与业务方案表 6-14。materialize_status 三列是详设 §8.6
 *  * 「物化失败保留可重试标记」的落点：异常只影响当次调用，状态才是运维重试的依据。</p>
 *
 * @author 项目实施组
 */
public class EmgScheme {

    /** 方案主键 */
    private Long schemeId;
    /** 方案编号，全局唯一 */
    private String schemeNo;
    /** 方案名称 */
    private String schemeName;
    /** 事件类型 */
    private String eventType;
    /** 关联事件 */
    private String eventRef;
    /** 行政区划代码 */
    private String regionCode;
    /** 方案描述 */
    private String description;
    /** 来源房间 ID */
    private Long roomId;
    /** 方案状态 DRAFT/PUBLISHED/SHARED/ARCHIVED */
    private String status;
    /** 当前版本号 */
    private Integer currentVersion;
    /** 发布人 */
    private Long publisherId;
    /** 发布时间 */
    private OffsetDateTime publishTime;
    /** 创建人 */
    private Long createdBy;
    /** 创建时间 */
    private OffsetDateTime createTime;
    /** 修改时间 */
    private OffsetDateTime updateTime;
    /** 逻辑删除标记 */
    private Boolean deleted;
    /** 物化状态 NONE/SUCCESS/FAILED */
    private String materializeStatus;
    /** 物化图层 ID */
    private Long materializeLayerId;
    /** 最近物化时间 */
    private OffsetDateTime materializeTime;
    /** 物化失败原因 */
    private String materializeNote;

    public Long getSchemeId() { return schemeId; }
    public void setSchemeId(Long schemeId) { this.schemeId = schemeId; }
    public String getSchemeNo() { return schemeNo; }
    public void setSchemeNo(String schemeNo) { this.schemeNo = schemeNo; }
    public String getSchemeName() { return schemeName; }
    public void setSchemeName(String schemeName) { this.schemeName = schemeName; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    public String getEventRef() { return eventRef; }
    public void setEventRef(String eventRef) { this.eventRef = eventRef; }
    public String getRegionCode() { return regionCode; }
    public void setRegionCode(String regionCode) { this.regionCode = regionCode; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Long getRoomId() { return roomId; }
    public void setRoomId(Long roomId) { this.roomId = roomId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getCurrentVersion() { return currentVersion; }
    public void setCurrentVersion(Integer currentVersion) { this.currentVersion = currentVersion; }
    public Long getPublisherId() { return publisherId; }
    public void setPublisherId(Long publisherId) { this.publisherId = publisherId; }
    public OffsetDateTime getPublishTime() { return publishTime; }
    public void setPublishTime(OffsetDateTime publishTime) { this.publishTime = publishTime; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public OffsetDateTime getCreateTime() { return createTime; }
    public void setCreateTime(OffsetDateTime createTime) { this.createTime = createTime; }
    public OffsetDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(OffsetDateTime updateTime) { this.updateTime = updateTime; }
    public Boolean getDeleted() { return deleted; }
    public void setDeleted(Boolean deleted) { this.deleted = deleted; }
    public String getMaterializeStatus() { return materializeStatus; }
    public void setMaterializeStatus(String materializeStatus) { this.materializeStatus = materializeStatus; }
    public Long getMaterializeLayerId() { return materializeLayerId; }
    public void setMaterializeLayerId(Long materializeLayerId) { this.materializeLayerId = materializeLayerId; }
    public OffsetDateTime getMaterializeTime() { return materializeTime; }
    public void setMaterializeTime(OffsetDateTime materializeTime) { this.materializeTime = materializeTime; }
    public String getMaterializeNote() { return materializeNote; }
    public void setMaterializeNote(String materializeNote) { this.materializeNote = materializeNote; }
}
