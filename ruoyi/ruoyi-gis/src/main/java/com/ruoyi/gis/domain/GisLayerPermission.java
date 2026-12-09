package com.ruoyi.gis.domain;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.util.Date;

/**
 * 图层权限（对应表 gis_layer_permission，详细设计 §5.3.6）。
 *
 * <p>三类授权对象（subject_type）：USER / ROLE / DEPT；
 * 三级权限（perm_level）：READ / EDIT / MANAGE。</p>
 *
 * @author 项目实施组
 */
public class GisLayerPermission {

    private Long permId;
    private Long layerId;
    /** 授权对象类型：USER / ROLE / DEPT */
    private String subjectType;
    /** 授权对象 ID */
    private Long subjectId;
    /** 权限级别：READ / EDIT / MANAGE */
    private String permLevel;
    private String createBy;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createTime;

    public Long getPermId() { return permId; }
    public void setPermId(Long permId) { this.permId = permId; }
    public Long getLayerId() { return layerId; }
    public void setLayerId(Long layerId) { this.layerId = layerId; }
    public String getSubjectType() { return subjectType; }
    public void setSubjectType(String subjectType) { this.subjectType = subjectType; }
    public Long getSubjectId() { return subjectId; }
    public void setSubjectId(Long subjectId) { this.subjectId = subjectId; }
    public String getPermLevel() { return permLevel; }
    public void setPermLevel(String permLevel) { this.permLevel = permLevel; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
}
