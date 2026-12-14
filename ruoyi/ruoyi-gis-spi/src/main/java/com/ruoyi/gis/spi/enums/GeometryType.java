package com.ruoyi.gis.spi.enums;

/**
 * 几何类型（契约层枚举，与平台内部字符串解耦）。
 *
 * @author 项目实施组
 */
public enum GeometryType {

    /** 点 */
    POINT,
    /** 线 */
    LINESTRING,
    /** 面 */
    POLYGON,
    /** 多点 */
    MULTIPOINT,
    /** 多线 */
    MULTILINESTRING,
    /** 多面 */
    MULTIPOLYGON,
    /** 几何集合 */
    GEOMETRYCOLLECTION
}
