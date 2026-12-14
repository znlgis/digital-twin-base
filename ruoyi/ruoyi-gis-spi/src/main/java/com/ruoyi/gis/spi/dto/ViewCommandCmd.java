package com.ruoyi.gis.spi.dto;

/**
 * 视图定位指令入参（SPI-11 IMapCommandSpi#viewCommand）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class ViewCommandCmd {

    /** 中心点 X */
    private final Double centerX;
    /** 中心点 Y */
    private final Double centerY;
    /** 坐标系 EPSG，必填 */
    private final Integer srid;
    /** 缩放级别 */
    private final Double zoom;
    /** 底图标识 */
    private final String basemapCode;

    public ViewCommandCmd(Double centerX, Double centerY, Integer srid, Double zoom, String basemapCode) {
        if (centerX == null) { throw new IllegalArgumentException("centerX 不能为空"); }
        if (centerY == null) { throw new IllegalArgumentException("centerY 不能为空"); }
        if (srid == null) { throw new IllegalArgumentException("srid 不能为空"); }
        this.centerX = centerX;
        this.centerY = centerY;
        this.srid = srid;
        this.zoom = zoom;
        this.basemapCode = basemapCode;
    }

    public Double getCenterX() { return centerX; }
    public Double getCenterY() { return centerY; }
    public Integer getSrid() { return srid; }
    public Double getZoom() { return zoom; }
    public String getBasemapCode() { return basemapCode; }
}
