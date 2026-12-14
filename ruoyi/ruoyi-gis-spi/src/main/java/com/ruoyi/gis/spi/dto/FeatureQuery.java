package com.ruoyi.gis.spi.dto;

import java.util.Map;
import java.util.Collections;

/**
 * 要素分页查询入参（SPI-02 IFeatureSpi#page）。
 *
 * <p>pageSize 上限 500（V1.2 §6.15.2）。</p>
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class FeatureQuery {

    /** 图层 ID */
    private final Long layerId;
    /** 页码，默认 1 */
    private final Integer pageNum;
    /** 每页条数，默认 20，上限 500 */
    private final Integer pageSize;
    /** 空间过滤 WKT，可空 */
    private final String whereWkt;
    /** 空间过滤坐标系，whereWkt 非空时必填 */
    private final Integer whereSrid;
    /** 属性精确匹配条件 */
    private final Map<String, Object> props;

    public FeatureQuery(Long layerId, Integer pageNum, Integer pageSize, String whereWkt, Integer whereSrid, Map<String, Object> props) {
        if (layerId == null) { throw new IllegalArgumentException("layerId 不能为空"); }
        this.layerId = layerId;
        this.pageNum = pageNum;
        this.pageSize = pageSize;
        this.whereWkt = whereWkt;
        this.whereSrid = whereSrid;
        this.props = props == null ? java.util.Collections.emptyMap() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(props));
    }

    public Long getLayerId() { return layerId; }
    public Integer getPageNum() { return pageNum; }
    public Integer getPageSize() { return pageSize; }
    public String getWhereWkt() { return whereWkt; }
    public Integer getWhereSrid() { return whereSrid; }
    public Map<String, Object> getProps() { return props; }
}
