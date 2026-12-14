package com.ruoyi.gis.spi.dto;

import java.util.List;
import java.util.Collections;

/**
 * 要素批量写入入参（SPI-02 IFeatureSpi#batchSave）。
 *
 * <p>单次批量上限 1000 条（V1.2 §6.15.1）。</p>
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class FeatureBatchCmd {

    /** 目标图层 ID */
    private final Long layerId;
    /** 坐标系统 EPSG，必填 */
    private final Integer srid;
    /** 要素清单，1—1000 条 */
    private final List<FeatureDto> features;

    public FeatureBatchCmd(Long layerId, Integer srid, List<FeatureDto> features) {
        if (layerId == null) { throw new IllegalArgumentException("layerId 不能为空"); }
        if (srid == null) { throw new IllegalArgumentException("srid 不能为空"); }
        this.layerId = layerId;
        this.srid = srid;
        this.features = features == null ? java.util.Collections.emptyList() : java.util.List.copyOf(features);
    }

    public Long getLayerId() { return layerId; }
    public Integer getSrid() { return srid; }
    public List<FeatureDto> getFeatures() { return features; }
}
