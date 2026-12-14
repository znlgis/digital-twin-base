package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;

/**
 * 图标实体（emg_icon）。
 *  *
 *  * <p>依据：V1.0 §5.6 代码 5-4 与业务方案表 6-10。数据库不存二进制：矢量存 svg_text
 *  * （已过内容安全校验），位图存 asset_id（经 SPI-05 上传）。二选一，不会同时为空
 *  * ——服务层在上传接口里保证，否则文件流接口无法决定回什么。</p>
 *
 * @author 项目实施组
 */
public class EmgIcon {

    /** 图标主键 */
    private Long iconId;
    /** 所属分类 */
    private Long categoryId;
    /** 图标名称 */
    private String iconName;
    /** 图标编码，全局唯一 */
    private String iconCode;
    /** 平台资产 ID，可空 */
    private String assetId;
    /** SVG 源码，可空 */
    private String svgText;
    /** MIME 类型 */
    private String mimeType;
    /** 宽度像素 */
    private Integer width;
    /** 高度像素 */
    private Integer height;
    /** 检索关键词，逗号分隔 */
    private String keywords;
    /** 作用域 SYSTEM/PERSONAL */
    private String scope;
    /** 状态 ON/OFF */
    private String status;
    /** 上传者 */
    private Long ownerId;
    /** 被引用次数 */
    private Integer useCount;
    /** 创建时间 */
    private OffsetDateTime createTime;
    /** 修改时间 */
    private OffsetDateTime updateTime;
    /** 逻辑删除标记 */
    private Boolean deleted;

    public Long getIconId() { return iconId; }
    public void setIconId(Long iconId) { this.iconId = iconId; }
    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }
    public String getIconName() { return iconName; }
    public void setIconName(String iconName) { this.iconName = iconName; }
    public String getIconCode() { return iconCode; }
    public void setIconCode(String iconCode) { this.iconCode = iconCode; }
    public String getAssetId() { return assetId; }
    public void setAssetId(String assetId) { this.assetId = assetId; }
    public String getSvgText() { return svgText; }
    public void setSvgText(String svgText) { this.svgText = svgText; }
    public String getMimeType() { return mimeType; }
    public void setMimeType(String mimeType) { this.mimeType = mimeType; }
    public Integer getWidth() { return width; }
    public void setWidth(Integer width) { this.width = width; }
    public Integer getHeight() { return height; }
    public void setHeight(Integer height) { this.height = height; }
    public String getKeywords() { return keywords; }
    public void setKeywords(String keywords) { this.keywords = keywords; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
    public Integer getUseCount() { return useCount; }
    public void setUseCount(Integer useCount) { this.useCount = useCount; }
    public OffsetDateTime getCreateTime() { return createTime; }
    public void setCreateTime(OffsetDateTime createTime) { this.createTime = createTime; }
    public OffsetDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(OffsetDateTime updateTime) { this.updateTime = updateTime; }
    public Boolean getDeleted() { return deleted; }
    public void setDeleted(Boolean deleted) { this.deleted = deleted; }
}
