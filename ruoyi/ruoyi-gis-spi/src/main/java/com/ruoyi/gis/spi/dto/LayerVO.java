package com.ruoyi.gis.spi.dto;

/**
 * 图层视图对象（SPI-01 / SPI-03 出参）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class LayerVO {

    private final Long layerId;
    private final String layerCode;
    private final String layerName;
    private final String layerType;
    private final String geometryType;
    private final Integer srid;
    private final String tableName;
    private final Long catalogId;
    private final String styleJson;
    private final Boolean isPublic;
    private final String status;

    public LayerVO(Long layerId, String layerCode, String layerName, String layerType, String geometryType,
                   Integer srid, String tableName, Long catalogId, String styleJson, Boolean isPublic, String status) {
        this.layerId = layerId;
        this.layerCode = layerCode;
        this.layerName = layerName;
        this.layerType = layerType;
        this.geometryType = geometryType;
        this.srid = srid;
        this.tableName = tableName;
        this.catalogId = catalogId;
        this.styleJson = styleJson;
        this.isPublic = isPublic;
        this.status = status;
    }

    public Long getLayerId() { return layerId; }
    public String getLayerCode() { return layerCode; }
    public String getLayerName() { return layerName; }
    public String getLayerType() { return layerType; }
    public String getGeometryType() { return geometryType; }
    public Integer getSrid() { return srid; }
    public String getTableName() { return tableName; }
    public Long getCatalogId() { return catalogId; }
    public String getStyleJson() { return styleJson; }
    public Boolean getIsPublic() { return isPublic; }
    public String getStatus() { return status; }
}
