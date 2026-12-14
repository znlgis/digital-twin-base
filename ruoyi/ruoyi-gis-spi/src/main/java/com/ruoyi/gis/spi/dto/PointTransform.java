package com.ruoyi.gis.spi.dto;

/**
 * 点坐标转换入参（SPI-04 ICrsSpi#transformPoint）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class PointTransform {

    /** X（经度或投影 X） */
    private final Double x;
    /** Y（纬度或投影 Y） */
    private final Double y;
    /** 源坐标系 EPSG */
    private final Integer fromSrid;
    /** 目标坐标系 EPSG */
    private final Integer toSrid;

    public PointTransform(Double x, Double y, Integer fromSrid, Integer toSrid) {
        if (x == null) { throw new IllegalArgumentException("x 不能为空"); }
        if (y == null) { throw new IllegalArgumentException("y 不能为空"); }
        if (fromSrid == null) { throw new IllegalArgumentException("fromSrid 不能为空"); }
        if (toSrid == null) { throw new IllegalArgumentException("toSrid 不能为空"); }
        this.x = x;
        this.y = y;
        this.fromSrid = fromSrid;
        this.toSrid = toSrid;
    }

    public Double getX() { return x; }
    public Double getY() { return y; }
    public Integer getFromSrid() { return fromSrid; }
    public Integer getToSrid() { return toSrid; }
}
