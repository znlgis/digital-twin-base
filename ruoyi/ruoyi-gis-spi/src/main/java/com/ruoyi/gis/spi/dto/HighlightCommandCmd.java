package com.ruoyi.gis.spi.dto;

/**
 * 高亮指令入参（SPI-11 IMapCommandSpi#highlightCommand）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class HighlightCommandCmd {

    /** 图层 ID */
    private final Long layerId;
    /** 要素 UUID */
    private final String featureUuid;
    /** 高亮时长毫秒，默认 3000 */
    private final Integer durationMs;

    public HighlightCommandCmd(Long layerId, String featureUuid, Integer durationMs) {
        if (layerId == null) { throw new IllegalArgumentException("layerId 不能为空"); }
        if (featureUuid == null || featureUuid.isEmpty()) { throw new IllegalArgumentException("featureUuid 不能为空"); }
        this.layerId = layerId;
        this.featureUuid = featureUuid;
        this.durationMs = durationMs;
    }

    public Long getLayerId() { return layerId; }
    public String getFeatureUuid() { return featureUuid; }
    public Integer getDurationMs() { return durationMs; }
}
