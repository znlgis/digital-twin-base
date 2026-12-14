package com.ruoyi.gis.spi.dto;

/**
 * 点坐标出参（SPI-04 出参）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class PointVO {

    /** X */
    private final Double x;
    /** Y */
    private final Double y;
    /** 坐标系 EPSG */
    private final Integer srid;

    public PointVO(Double x, Double y, Integer srid) {
        if (x == null) { throw new IllegalArgumentException("x 不能为空"); }
        if (y == null) { throw new IllegalArgumentException("y 不能为空"); }
        if (srid == null) { throw new IllegalArgumentException("srid 不能为空"); }
        this.x = x;
        this.y = y;
        this.srid = srid;
    }

    public Double getX() { return x; }
    public Double getY() { return y; }
    public Integer getSrid() { return srid; }
}
