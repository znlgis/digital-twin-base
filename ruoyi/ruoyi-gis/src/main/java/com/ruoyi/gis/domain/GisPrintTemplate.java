package com.ruoyi.gis.domain;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.util.Date;

/**
 * 出图模板（对应表 gis_print_template，§5.5.3）。
 *
 * <p>page_config：paper/orientation/margin/dpi；
 * layout_config：title/subtitle/scaleBar/northArrow/legend/grid/infoBlock。</p>
 *
 * @author 项目实施组
 */
public class GisPrintTemplate {

    private Long templateId;
    private String templateName;
    private String pageConfig;
    private String layoutConfig;
    /** 是否共享：0 私有 1 共享 */
    private String isShared;
    private Long ownerId;
    private String delFlag;
    private String createBy;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createTime;
    private String updateBy;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date updateTime;

    public Long getTemplateId() { return templateId; }
    public void setTemplateId(Long templateId) { this.templateId = templateId; }
    public String getTemplateName() { return templateName; }
    public void setTemplateName(String templateName) { this.templateName = templateName; }
    public String getPageConfig() { return pageConfig; }
    public void setPageConfig(String pageConfig) { this.pageConfig = pageConfig; }
    public String getLayoutConfig() { return layoutConfig; }
    public void setLayoutConfig(String layoutConfig) { this.layoutConfig = layoutConfig; }
    public String getIsShared() { return isShared; }
    public void setIsShared(String isShared) { this.isShared = isShared; }
    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
    public String getUpdateBy() { return updateBy; }
    public void setUpdateBy(String updateBy) { this.updateBy = updateBy; }
    public Date getUpdateTime() { return updateTime; }
    public void setUpdateTime(Date updateTime) { this.updateTime = updateTime; }
}
