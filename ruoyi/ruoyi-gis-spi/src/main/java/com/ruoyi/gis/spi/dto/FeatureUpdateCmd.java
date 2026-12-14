package com.ruoyi.gis.spi.dto;

import java.util.Map;

/**
 * 要素单条更新入参（SPI-02 IFeatureSpi#update）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class FeatureUpdateCmd {

    /** 图层 ID */
    private final Long layerId;
    /** 要素 UUID */
    private final String featureUuid;
    /** 新几何 WKT，可空（仅改属性时为空） */
    private final String wkt;
    /** 待更新属性 */
    private final Map<String, Object> props;

    public FeatureUpdateCmd(Long layerId, String featureUuid, String wkt, Map<String, Object> props) {
        if (layerId == null) { throw new IllegalArgumentException("layerId 不能为空"); }
        if (featureUuid == null || featureUuid.isEmpty()) { throw new IllegalArgumentException("featureUuid 不能为空"); }
        this.layerId = layerId;
        this.featureUuid = featureUuid;
        this.wkt = wkt;
        this.props = props == null ? java.util.Collections.emptyMap() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(props));
    }

    public Long getLayerId() { return layerId; }
    public String getFeatureUuid() { return featureUuid; }
    public String getWkt() { return wkt; }
    public Map<String, Object> getProps() { return props; }
}
