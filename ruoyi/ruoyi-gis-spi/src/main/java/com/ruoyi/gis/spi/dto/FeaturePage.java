package com.ruoyi.gis.spi.dto;

import java.util.List;
import java.util.Collections;

/**
 * 要素分页结果（SPI-02 / SPI-03 出参）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class FeaturePage {

    /** 总条数 */
    private final Long total;
    /** 当前页 */
    private final Integer pageNum;
    /** 每页条数 */
    private final Integer pageSize;
    /** 结果集，无数据时为空集合而非 null */
    private final List<FeatureDto> rows;

    public FeaturePage(Long total, Integer pageNum, Integer pageSize, List<FeatureDto> rows) {
        if (total == null) { throw new IllegalArgumentException("total 不能为空"); }
        if (pageNum == null) { throw new IllegalArgumentException("pageNum 不能为空"); }
        if (pageSize == null) { throw new IllegalArgumentException("pageSize 不能为空"); }
        this.total = total;
        this.pageNum = pageNum;
        this.pageSize = pageSize;
        this.rows = rows == null ? java.util.Collections.emptyList() : java.util.List.copyOf(rows);
    }

    public Long getTotal() { return total; }
    public Integer getPageNum() { return pageNum; }
    public Integer getPageSize() { return pageSize; }
    public List<FeatureDto> getRows() { return rows; }
}
