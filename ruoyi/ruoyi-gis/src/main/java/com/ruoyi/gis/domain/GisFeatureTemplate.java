package com.ruoyi.gis.domain;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.util.Date;

/**
 * 属性模板（对应表 gis_feature_template，API-508 ~ API-510）。
 *
 * <p>依据：详细设计 §6.9 末尾：<b>模板变更采取"新增版本"而非原地修改</b>——
 * field_defs 变更后版本号加 1，已绑定该模板的图层继续使用原版本，
 * 避免历史要素的属性字段突然失效。</p>
 *
 * @author 项目实施组
 */
public class GisFeatureTemplate {

    private Long templateId;
    private String templateName;
    private String templateCode;
    /** 字段定义 JSON 数组：key/label/type/required/options/validation */
    private String fieldDefs;
    private String defaultStyle;
    private Integer version;
    private String remark;
    private String delFlag;
    private String createBy;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createTime;

    public Long getTemplateId() { return templateId; }
    public void setTemplateId(Long templateId) { this.templateId = templateId; }
    public String getTemplateName() { return templateName; }
    public void setTemplateName(String templateName) { this.templateName = templateName; }
    public String getTemplateCode() { return templateCode; }
    public void setTemplateCode(String templateCode) { this.templateCode = templateCode; }
    public String getFieldDefs() { return fieldDefs; }
    public void setFieldDefs(String fieldDefs) { this.fieldDefs = fieldDefs; }
    public String getDefaultStyle() { return defaultStyle; }
    public void setDefaultStyle(String defaultStyle) { this.defaultStyle = defaultStyle; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
}
