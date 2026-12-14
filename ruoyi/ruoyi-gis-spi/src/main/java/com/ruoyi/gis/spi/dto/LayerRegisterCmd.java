package com.ruoyi.gis.spi.dto;

import com.ruoyi.gis.spi.enums.GeometryType;

/**
 * 图层注册入参（SPI-01 ILayerSpi#registerLayer）。
 * 
 * <p>坐标与范围一律显式携带 srid，方法内部不得假定 4490。</p>
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class LayerRegisterCmd {

    /** 图层编码：全局唯一，重复注册抛 LAYER_CODE_DUPLICATED */
    private final String layerCode;
    /** 图层名称 */
    private final String layerName;
    /** 几何类型 */
    private final GeometryType geometryType;
    /** 坐标系 EPSG 编码，必填 */
    private final Integer srid;
    /** 所属目录 ID，可空（为空时挂到平台默认目录） */
    private final Long catalogId;
    /** 样式 JSON，可空 */
    private final String styleJson;
    /** 是否公开 */
    private final Boolean isPublic;
    /** 业务来源标记（如 emg），可空 */
    private final String sourceTag;

    public LayerRegisterCmd(String layerCode, String layerName, GeometryType geometryType, Integer srid,
                            Long catalogId, String styleJson, Boolean isPublic, String sourceTag) {
        if (layerCode == null || layerCode.isEmpty()) {
            throw new IllegalArgumentException("layerCode 不能为空");
        }
        if (geometryType == null) {
            throw new IllegalArgumentException("geometryType 不能为空");
        }
        if (srid == null) {
            throw new IllegalArgumentException("srid 必须显式给出，不得为 null");
        }
        this.layerCode = layerCode;
        this.layerName = layerName;
        this.geometryType = geometryType;
        this.srid = srid;
        this.catalogId = catalogId;
        this.styleJson = styleJson;
        this.isPublic = isPublic;
        this.sourceTag = sourceTag;
    }

    public String getLayerCode() { return layerCode; }
    public String getLayerName() { return layerName; }
    public GeometryType getGeometryType() { return geometryType; }
    public Integer getSrid() { return srid; }
    public Long getCatalogId() { return catalogId; }
    public String getStyleJson() { return styleJson; }
    public Boolean getIsPublic() { return isPublic; }
    public String getSourceTag() { return sourceTag; }
}
