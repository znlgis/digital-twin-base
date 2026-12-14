package com.ruoyi.gis.spi.dto;

import java.util.List;
import java.util.Collections;

/**
 * 空间查询入参（SPI-03 ISpatialQuerySpi）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class SpatialQuery {

    /** 目标图层集合，1—50 个 */
    private final List<Long> layerIds;
    /** 查询几何 WKT（范围、缓冲面或叠加图形） */
    private final String wkt;
    /** 查询几何坐标系 EPSG，必填 */
    private final Integer srid;
    /** 空间关系：INTERSECTS / CONTAINS / WITHIN */
    private final String relation;
    /** 缓冲距离（米），仅 byBuffer 使用 */
    private final Double bufferDistance;
    /** 页码，默认 1 */
    private final Integer pageNum;
    /** 每页条数，默认 50，上限 500 */
    private final Integer pageSize;

    public SpatialQuery(List<Long> layerIds, String wkt, Integer srid, String relation, Double bufferDistance, Integer pageNum, Integer pageSize) {
        if (wkt == null || wkt.isEmpty()) { throw new IllegalArgumentException("wkt 不能为空"); }
        if (srid == null) { throw new IllegalArgumentException("srid 不能为空"); }
        this.layerIds = layerIds == null ? java.util.Collections.emptyList() : java.util.List.copyOf(layerIds);
        this.wkt = wkt;
        this.srid = srid;
        this.relation = relation;
        this.bufferDistance = bufferDistance;
        this.pageNum = pageNum;
        this.pageSize = pageSize;
    }

    public List<Long> getLayerIds() { return layerIds; }
    public String getWkt() { return wkt; }
    public Integer getSrid() { return srid; }
    public String getRelation() { return relation; }
    public Double getBufferDistance() { return bufferDistance; }
    public Integer getPageNum() { return pageNum; }
    public Integer getPageSize() { return pageSize; }
}
