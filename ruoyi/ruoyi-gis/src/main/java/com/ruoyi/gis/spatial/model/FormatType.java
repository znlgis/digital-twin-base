package com.ruoyi.gis.spatial.model;

/**
 * 空间数据格式。
 *
 * <p>与引擎路由绑定：默认 GeoToolsEngine（纯 Java），仅 FileGDB 需要 GDAL 引擎。
 * 路由关系见设计说明书 4.3 节表 4-2。</p>
 *
 * @author 项目实施组
 */
public enum FormatType {

    /** ESRI Shapefile（zip 包或目录） */
    SHP(false),
    /** GeoJSON */
    GEOJSON(false),
    /** GeoPackage */
    GEOPACKAGE(false),
    /** ESRI FileGeodatabase（GeoTools 无原生支持，需 GDAL 引擎） */
    FILEGDB(true),
    /** PostGIS 表（JDBC 直连） */
    POSTGIS(false),
    /** 未知格式 */
    UNKNOWN(false);

    /** 是否需要 GDAL 原生引擎 */
    private final boolean requiresGdal;

    FormatType(boolean requiresGdal) {
        this.requiresGdal = requiresGdal;
    }

    /**
     * 是否需要 GDAL 原生引擎（决定是否切 GdalEngine）。
     *
     * @return true 表示需要 GDAL
     */
    public boolean isRequiresGdal() {
        return requiresGdal;
    }
}
