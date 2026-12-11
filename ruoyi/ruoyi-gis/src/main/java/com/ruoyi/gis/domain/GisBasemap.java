package com.ruoyi.gis.domain;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.util.Date;

/**
 * 底图配置实体（对应表 gis_basemap）。
 *
 * <p>此前底图只在部署侧 style.json 里硬编码，管理端改不了；
 * 这张表与配套接口让「默认底图 / 备选底图」成为可管理数据。</p>
 *
 * @author 项目实施组
 */
public class GisBasemap {

    private Long basemapId;
    private String basemapName;
    /** 类型：STYLE（MapLibre 样式）/ XYZ / WMTS / WMS / TILES3D / TERRAIN */
    private String basemapType;
    /** STYLE 类型填样式地址，其余填瓦片模板 */
    private String urlTemplate;
    private Integer srid;
    private Integer minZoom;
    private Integer maxZoom;
    private String attribution;
    private String thumbnailPath;
    /** '1' 表示默认底图（全局唯一，见 uk_basemap_default） */
    private String isDefault;
    private Integer sortOrder;
    private String status;
    private String delFlag;
    private String createBy;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createTime;
    private String updateBy;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date updateTime;

    public Long getBasemapId() { return basemapId; }
    public void setBasemapId(Long basemapId) { this.basemapId = basemapId; }
    public String getBasemapName() { return basemapName; }
    public void setBasemapName(String basemapName) { this.basemapName = basemapName; }
    public String getBasemapType() { return basemapType; }
    public void setBasemapType(String basemapType) { this.basemapType = basemapType; }
    public String getUrlTemplate() { return urlTemplate; }
    public void setUrlTemplate(String urlTemplate) { this.urlTemplate = urlTemplate; }
    public Integer getSrid() { return srid; }
    public void setSrid(Integer srid) { this.srid = srid; }
    public Integer getMinZoom() { return minZoom; }
    public void setMinZoom(Integer minZoom) { this.minZoom = minZoom; }
    public Integer getMaxZoom() { return maxZoom; }
    public void setMaxZoom(Integer maxZoom) { this.maxZoom = maxZoom; }
    public String getAttribution() { return attribution; }
    public void setAttribution(String attribution) { this.attribution = attribution; }
    public String getThumbnailPath() { return thumbnailPath; }
    public void setThumbnailPath(String thumbnailPath) { this.thumbnailPath = thumbnailPath; }
    public String getIsDefault() { return isDefault; }
    public void setIsDefault(String isDefault) { this.isDefault = isDefault; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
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
