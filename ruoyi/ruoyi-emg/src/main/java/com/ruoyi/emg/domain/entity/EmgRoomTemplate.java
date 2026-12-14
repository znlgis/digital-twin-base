package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;

/**
 * 事件模板实体（emg_room_template）。
 *  *
 *  * <p>依据：V1.0 §5.6 代码 5-4、业务方案 §5.7 表 5-11。layer_schema 是模板应用（E609）的
 *  * 唯一数据源：它的 layers[].plots[] 就是「将要在房间里创建的图元清单」，
 *  * 因此模板应用的幂等键必须从它派生（见 {@code EmgTemplateServiceImpl#plotIdOf}）。</p>
 *
 * @author 项目实施组
 */
public class EmgRoomTemplate {

    /** 模板主键 */
    private Long templateId;
    /** 模板名称 */
    private String templateName;
    /** 适用事件类型 */
    private String eventType;
    /** 默认展开的图标分类 */
    private Long iconCategoryId;
    /** 图层结构 JSON 文本 */
    private String layerSchema;
    /** 配色 JSON 文本 */
    private String colorScheme;
    /** 是否该类型默认模板 */
    private Boolean isDefault;
    /** 状态 ON/OFF */
    private String status;
    /** 作用域 SYSTEM/PERSONAL */
    private String scope;
    /** 属主 */
    private Long ownerId;
    /** 创建时间 */
    private OffsetDateTime createTime;
    /** 修改时间 */
    private OffsetDateTime updateTime;

    public Long getTemplateId() { return templateId; }
    public void setTemplateId(Long templateId) { this.templateId = templateId; }
    public String getTemplateName() { return templateName; }
    public void setTemplateName(String templateName) { this.templateName = templateName; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    public Long getIconCategoryId() { return iconCategoryId; }
    public void setIconCategoryId(Long iconCategoryId) { this.iconCategoryId = iconCategoryId; }
    public String getLayerSchema() { return layerSchema; }
    public void setLayerSchema(String layerSchema) { this.layerSchema = layerSchema; }
    public String getColorScheme() { return colorScheme; }
    public void setColorScheme(String colorScheme) { this.colorScheme = colorScheme; }
    public Boolean getIsDefault() { return isDefault; }
    public void setIsDefault(Boolean isDefault) { this.isDefault = isDefault; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
    public OffsetDateTime getCreateTime() { return createTime; }
    public void setCreateTime(OffsetDateTime createTime) { this.createTime = createTime; }
    public OffsetDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(OffsetDateTime updateTime) { this.updateTime = updateTime; }
}
