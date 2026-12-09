package com.ruoyi.gis.spatial.model;

/**
 * 统一几何类型。
 *
 * <p>SHP、GeoJSON、PostGIS 各自的几何类型命名在此收敛为同一枚举，
 * 上层不感知数据来源格式。</p>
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
    /** 几何集合或类型未知 */
    GEOMETRY;

    /**
     * 是否支持写入要素物理表；GEOMETRY 因无法确定列类型不支持。
     *
     * @return true 表示可直接建表写入
     */
    public boolean isConcrete() {
        return this != GEOMETRY;
    }
}
