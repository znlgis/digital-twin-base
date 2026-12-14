package com.ruoyi.gis.spi.dto;

/**
 * WKT 坐标转换入参（SPI-04 ICrsSpi#transformWkt）。
 *
 * <p>源与目标 srid 都必须显式给出，不允许隐式按 4490 处理。</p>
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class WktTransform {

    /** 待转换 WKT */
    private final String wkt;
    /** 源坐标系 EPSG */
    private final Integer fromSrid;
    /** 目标坐标系 EPSG */
    private final Integer toSrid;

    public WktTransform(String wkt, Integer fromSrid, Integer toSrid) {
        if (wkt == null || wkt.isEmpty()) { throw new IllegalArgumentException("wkt 不能为空"); }
        if (fromSrid == null) { throw new IllegalArgumentException("fromSrid 不能为空"); }
        if (toSrid == null) { throw new IllegalArgumentException("toSrid 不能为空"); }
        this.wkt = wkt;
        this.fromSrid = fromSrid;
        this.toSrid = toSrid;
    }

    public String getWkt() { return wkt; }
    public Integer getFromSrid() { return fromSrid; }
    public Integer getToSrid() { return toSrid; }
}
