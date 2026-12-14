package com.ruoyi.gis.spatial.impl;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.io.WKTReader;
import org.locationtech.jts.io.WKTWriter;
import org.springframework.stereotype.Component;

/**
 * SPI-04 坐标转换的门面：把 WKT / 点级转换收敛在 spatial 包内。
 *
 * <p>为什么不把 JTS 与 GeoTools 直接写进 {@code com.ruoyi.gis.spi.impl}：
 * 架构测试（ArchitectureTest）规定 OGU4J 只允许出现在 spatial 包内，
 * 且坐标转换口径必须唯一——实现层若各自转一次，4490/4326 的“视为等同”策略会被绕开。</p>
 *
 * @author 项目实施组
 */
@Component
public class CrsTransformFacade {

    private final TransformService transformService;
    private final GeometryFactory geometryFactory = new GeometryFactory();

    public CrsTransformFacade(TransformService transformService) {
        this.transformService = transformService;
    }

    /**
     * 转换 WKT。
     *
     * @param wkt      源 WKT
     * @param fromSrid 源坐标系
     * @param toSrid   目标坐标系
     * @return 目标坐标系下的 WKT
     * @throws GisBizException 坐标系无法识别（2002）或 WKT 非法（2001）
     */
    public String transformWkt(String wkt, int fromSrid, int toSrid) {
        if (wkt == null || wkt.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "wkt 不能为空");
        }
        Geometry geom;
        try {
            geom = new WKTReader(geometryFactory).read(wkt);
        } catch (Exception e) {
            throw new GisBizException(GisErrorCode.SPATIAL_PARSE_FAILED, "WKT 解析失败：" + e.getMessage());
        }
        Geometry converted = transformGeometry(geom, fromSrid, toSrid);
        return new WKTWriter().write(converted);
    }

    /**
     * 转换单点。
     *
     * @param x        源 X
     * @param y        源 Y
     * @param fromSrid 源坐标系
     * @param toSrid   目标坐标系
     * @return 目标坐标系下的坐标数组 [x, y]
     */
    public double[] transformPoint(double x, double y, int fromSrid, int toSrid) {
        Geometry point = geometryFactory.createPoint(new Coordinate(x, y));
        point.setSRID(fromSrid);
        Geometry converted = transformGeometry(point, fromSrid, toSrid);
        Coordinate c = converted.getCoordinate();
        return new double[]{c.x, c.y};
    }

    /**
     * 转换几何，统一走 TransformService 的路由策略。
     *
     * @param geom   源几何
     * @param source 源坐标系
     * @param target 目标坐标系
     * @return 转换后的几何
     */
    public Geometry transformGeometry(Geometry geom, int source, int target) {
        try {
            return transformService.transformGeometry(geom, source, target);
        } catch (GisBizException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new GisBizException(GisErrorCode.CRS_RECOGNIZE_FAILED,
                    "坐标转换失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    /**
     * 解析 WKT 为 JTS 几何。
     *
     * @param wkt WKT 文本
     * @return 几何
     * @throws GisBizException WKT 非法（2001）
     */
    public Geometry parseWkt(String wkt) {
        if (wkt == null || wkt.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "wkt 不能为空");
        }
        try {
            return new WKTReader(geometryFactory).read(wkt);
        } catch (Exception e) {
            throw new GisBizException(GisErrorCode.SPATIAL_PARSE_FAILED, "WKT 解析失败：" + e.getMessage());
        }
    }

    /**
     * JTS 几何转 GeoJSON 结构（平台要素服务入参形态）。
     *
     * @param geom 几何
     * @return GeoJSON Map（{type, coordinates}）
     */
    public java.util.Map<String, Object> toGeoJsonMap(Geometry geom) {
        if (geom == null || geom.isEmpty()) {
            throw new GisBizException(GisErrorCode.GEOMETRY_EMPTY_OR_OUT_OF_BOUNDS, "几何为空");
        }
        String json = new org.geotools.geojson.geom.GeometryJSON().toString(geom);
        return com.alibaba.fastjson2.JSON.parseObject(json);
    }

    /**
     * GeoJSON 结构转 WKT。
     *
     * @param map GeoJSON Map（{type, coordinates}）
     * @return WKT 文本
     */
    @SuppressWarnings("unchecked")
    public String toWkt(java.util.Map<String, Object> map) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        try {
            String json = com.alibaba.fastjson2.JSON.toJSONString(map);
            Geometry geom = new org.geotools.geojson.geom.GeometryJSON().read(new java.io.StringReader(json));
            return new WKTWriter().write(geom);
        } catch (Exception e) {
            throw new GisBizException(GisErrorCode.SPATIAL_PARSE_FAILED,
                    "GeoJSON 解析失败：" + e.getMessage());
        }
    }
}
