package com.ruoyi.gis.spi.enums;

/**
 * 空间关系（对应 PostGIS ST_Intersects / ST_Contains / ST_Within）。
 *
 * @author 项目实施组
 */
public enum SpatialRelation {

    /** 相交 */
    INTERSECTS,
    /** 包含 */
    CONTAINS,
    /** 被包含 */
    WITHIN
}
