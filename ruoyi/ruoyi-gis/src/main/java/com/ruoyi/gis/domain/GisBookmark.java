package com.ruoyi.gis.domain;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.util.Date;

/**
 * 地图书签（对应表 gis_bookmark，API-601 ~ API-605）。
 *
 * <p>依据：详细设计 §6.10：书签保存视图状态 JSON，与地图工程文件结构保持兼容，
 * 便于后续以工程文件形式加载。</p>
 *
 * @author 项目实施组
 */
public class GisBookmark {

    private Long bookmarkId;
    private String bookmarkName;
    private String description;
    /** 视图状态 JSON（center/zoom/pitch/bearing/engine/layers/drawings） */
    private String viewState;
    private String thumbnailPath;
    /** 可见范围：0 私有 1 部门 2 公开 */
    private String scopeType;
    private Long ownerId;
    private Long deptId;
    private Integer sortOrder;
    private String delFlag;
    private String createBy;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createTime;

    public Long getBookmarkId() { return bookmarkId; }
    public void setBookmarkId(Long bookmarkId) { this.bookmarkId = bookmarkId; }
    public String getBookmarkName() { return bookmarkName; }
    public void setBookmarkName(String bookmarkName) { this.bookmarkName = bookmarkName; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getViewState() { return viewState; }
    public void setViewState(String viewState) { this.viewState = viewState; }
    public String getThumbnailPath() { return thumbnailPath; }
    public void setThumbnailPath(String thumbnailPath) { this.thumbnailPath = thumbnailPath; }
    public String getScopeType() { return scopeType; }
    public void setScopeType(String scopeType) { this.scopeType = scopeType; }
    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
    public Long getDeptId() { return deptId; }
    public void setDeptId(Long deptId) { this.deptId = deptId; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
}
