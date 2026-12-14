package com.ruoyi.gis.spi.dto;

import java.util.Map;

/**
 * 要素入参（SPI-02 IFeatureSpi#batchSave）。
 *
 * <p>wkt 为必填；坐标系在命令层显式给出，不在要素上重复携带。</p>
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class FeatureDto {

    /** 要素 UUID，可空（空则由平台生成） */
    private final String featureUuid;
    /** 几何 WKT，必填 */
    private final String wkt;
    /** 属性集合，可空 */
    private final Map<String, Object> props;

    public FeatureDto(String featureUuid, String wkt, Map<String, Object> props) {
        if (wkt == null || wkt.isEmpty()) { throw new IllegalArgumentException("wkt 不能为空"); }
        this.featureUuid = featureUuid;
        this.wkt = wkt;
        this.props = props == null ? java.util.Collections.emptyMap() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(props));
    }

    public String getFeatureUuid() { return featureUuid; }
    public String getWkt() { return wkt; }
    public Map<String, Object> getProps() { return props; }
}
