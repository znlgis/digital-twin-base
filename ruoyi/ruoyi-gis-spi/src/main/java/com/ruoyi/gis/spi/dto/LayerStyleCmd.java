package com.ruoyi.gis.spi.dto;

/**
 * 图层样式更新入参（SPI-01 ILayerSpi#updateStyle）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class LayerStyleCmd {

    /** 图层 ID */
    private final Long layerId;
    /** 样式 JSON */
    private final String styleJson;

    public LayerStyleCmd(Long layerId, String styleJson) {
        if (layerId == null) { throw new IllegalArgumentException("layerId 不能为空"); }
        if (styleJson == null || styleJson.isEmpty()) { throw new IllegalArgumentException("styleJson 不能为空"); }
        this.layerId = layerId;
        this.styleJson = styleJson;
    }

    public Long getLayerId() { return layerId; }
    public String getStyleJson() { return styleJson; }
}
