package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;

/**
 * 方案版本实体（emg_scheme_version）。
 *  *
 *  * <p>依据：V1.0 §5.7 代码 5-5 与业务方案表 6-15。snapshot_data 是库内权威副本
 *  * （脚本头取舍 2），snapshot_path 与 snapshot_status 是对象存储副本的状态；
 *  * 两者分离后「版本可读」不再依赖存储可用性。</p>
 *
 * @author 项目实施组
 */
public class EmgSchemeVersion {

    /** 版本主键 */
    private Long versionId;
    /** 所属方案 ID */
    private Long schemeId;
    /** 方案内版本号 */
    private Integer versionNo;
    /** 对象存储路径，可空 */
    private String snapshotPath;
    /** 快照字节数 */
    private Long snapshotSize;
    /** SHA-256 摘要 */
    private String checksum;
    /** 快照正文 JSON 文本 */
    private String snapshotData;
    /** 冻结时房间最大序号 */
    private Long snapshotSeq;
    /** 图形数 */
    private Integer plotCount;
    /** 动作绑定数 */
    private Integer actionCount;
    /** 变更说明 */
    private String changeNote;
    /** 归档人 */
    private Long createdBy;
    /** 归档时间 */
    private OffsetDateTime createTime;
    /** 是否曾发布 */
    private Boolean isPublished;
    /** 快照文件状态 PENDING/READY/FAILED */
    private String snapshotStatus;

    public Long getVersionId() { return versionId; }
    public void setVersionId(Long versionId) { this.versionId = versionId; }
    public Long getSchemeId() { return schemeId; }
    public void setSchemeId(Long schemeId) { this.schemeId = schemeId; }
    public Integer getVersionNo() { return versionNo; }
    public void setVersionNo(Integer versionNo) { this.versionNo = versionNo; }
    public String getSnapshotPath() { return snapshotPath; }
    public void setSnapshotPath(String snapshotPath) { this.snapshotPath = snapshotPath; }
    public Long getSnapshotSize() { return snapshotSize; }
    public void setSnapshotSize(Long snapshotSize) { this.snapshotSize = snapshotSize; }
    public String getChecksum() { return checksum; }
    public void setChecksum(String checksum) { this.checksum = checksum; }
    public String getSnapshotData() { return snapshotData; }
    public void setSnapshotData(String snapshotData) { this.snapshotData = snapshotData; }
    public Long getSnapshotSeq() { return snapshotSeq; }
    public void setSnapshotSeq(Long snapshotSeq) { this.snapshotSeq = snapshotSeq; }
    public Integer getPlotCount() { return plotCount; }
    public void setPlotCount(Integer plotCount) { this.plotCount = plotCount; }
    public Integer getActionCount() { return actionCount; }
    public void setActionCount(Integer actionCount) { this.actionCount = actionCount; }
    public String getChangeNote() { return changeNote; }
    public void setChangeNote(String changeNote) { this.changeNote = changeNote; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public OffsetDateTime getCreateTime() { return createTime; }
    public void setCreateTime(OffsetDateTime createTime) { this.createTime = createTime; }
    public Boolean getIsPublished() { return isPublished; }
    public void setIsPublished(Boolean isPublished) { this.isPublished = isPublished; }
    public String getSnapshotStatus() { return snapshotStatus; }
    public void setSnapshotStatus(String snapshotStatus) { this.snapshotStatus = snapshotStatus; }
}
