package com.ruoyi.gis.domain;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.util.Date;

/**
 * 图层元数据实体（对应表 gis_layer）。
 *
 * <p>字段与详细设计 §5.3.2 的 DDL 一一对应。</p>
 *
 * @author 项目实施组
 */
public class GisLayer {

    private Long layerId;
    private Long catalogId;
    private String layerName;
    private String layerCode;
    private String tableName;
    private String layerType;
    private String geometryType;
    private Integer srid;
    private Integer publishSrid;
    private Long templateId;
    private String dataSource;
    private Long assetId;
    private Integer featureCount;
    private Integer minZoom;
    private Integer maxZoom;
    /**
     * 层内排序（同目录内升序）。
     *
     * <p>管理端拖拽维护，门户只读：门户树的顺序 = 目录 sort_order → 图层 sort_order。
     * 此前顺序只能靠 layer_id 隐含，管理端无法定制。</p>
     */
    private Integer sortOrder;
    private String styleJson;
    private String isPublic;
    private String status;
    private String delFlag;
    private String createBy;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createTime;
    private String updateBy;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date updateTime;

    /** 双精度范围（由 bbox 几何转出，方便前端使用） */
    private Double minX;
    private Double minY;
    private Double maxX;
    private Double maxY;

    public Long getLayerId() { return layerId; }
    public void setLayerId(Long layerId) { this.layerId = layerId; }
    public Long getCatalogId() { return catalogId; }
    public void setCatalogId(Long catalogId) { this.catalogId = catalogId; }
    public String getLayerName() { return layerName; }
    public void setLayerName(String layerName) { this.layerName = layerName; }
    public String getLayerCode() { return layerCode; }
    public void setLayerCode(String layerCode) { this.layerCode = layerCode; }
    public String getTableName() { return tableName; }
    public void setTableName(String tableName) { this.tableName = tableName; }
    public String getLayerType() { return layerType; }
    public void setLayerType(String layerType) { this.layerType = layerType; }
    public String getGeometryType() { return geometryType; }
    public void setGeometryType(String geometryType) { this.geometryType = geometryType; }
    public Integer getSrid() { return srid; }
    public void setSrid(Integer srid) { this.srid = srid; }
    public Integer getPublishSrid() { return publishSrid; }
    public void setPublishSrid(Integer publishSrid) { this.publishSrid = publishSrid; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public Long getTemplateId() { return templateId; }
    public void setTemplateId(Long templateId) { this.templateId = templateId; }
    public String getDataSource() { return dataSource; }
    public void setDataSource(String dataSource) { this.dataSource = dataSource; }
    public Long getAssetId() { return assetId; }
    public void setAssetId(Long assetId) { this.assetId = assetId; }
    public Integer getFeatureCount() { return featureCount; }
    public void setFeatureCount(Integer featureCount) { this.featureCount = featureCount; }
    public Integer getMinZoom() { return minZoom; }
    public void setMinZoom(Integer minZoom) { this.minZoom = minZoom; }
    public Integer getMaxZoom() { return maxZoom; }
    public void setMaxZoom(Integer maxZoom) { this.maxZoom = maxZoom; }
    public String getStyleJson() { return styleJson; }
    public void setStyleJson(String styleJson) { this.styleJson = styleJson; }
    public String getIsPublic() { return isPublic; }
    public void setIsPublic(String isPublic) { this.isPublic = isPublic; }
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
    public Double getMinX() { return minX; }
    public void setMinX(Double minX) { this.minX = minX; }
    public Double getMinY() { return minY; }
    public void setMinY(Double minY) { this.minY = minY; }
    public Double getMaxX() { return maxX; }
    public void setMaxX(Double maxX) { this.maxX = maxX; }
    public Double getMaxY() { return maxY; }
    public void setMaxY(Double maxY) { this.maxY = maxY; }
}
