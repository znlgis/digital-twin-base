package com.ruoyi.gis.spatial.impl;

import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.spatial.SpatialException;
import com.ruoyi.gis.spatial.model.GeometryType;
import com.ruoyi.gis.spatial.model.SpatialFeature;
import com.ruoyi.gis.spatial.model.SpatialLayer;
import com.znlgis.ogu4j.engine.util.CrsUtil;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryCollection;
import org.locationtech.jts.geom.GeometryFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * 坐标转换服务。
 *
 * <p>依据：详细设计 §4.6（坐标转换与精度控制）。底座坐标系口径：
 * 存储 EPSG:4490、发布 EPSG:3857、允许导出 4490/4326（设计基线 1.3）。</p>
 *
 * <h3>为什么以 EPSG:4326 为中转</h3>
 * <p>GeoTools 3x 的 {@code CRS.findMathTransform} 在直接转换 <b>CGCS2000 (EPSG:4490)</b> 时
 * 会抛 {@code OperationNotFoundException: Bursa wolf parameters required}——
 * 因为 4490 到 WGS84 系需要 7 参数基准转换，而 GeoTools 的 EPSG 库里没有内置该基准转换
 * （本项在 V2 验证中实测确认：{@code 4490->3857}、{@code 4490->4326} 全部失败，
 * 而 {@code 4326->3857} 成功且与 GDAL 基准一致到 1e-8 度）。</p>
 *
 * <p>处置方式：<b>把 4490 与 4326 视为等价</b>。CGCS2000 与 WGS84(ITRF) 在 2000.0 历元对齐，
 * 两者差异在厘米级（远小于方案 §12.1 规定的 1 米误差阈值），
 * 国内 GIS 工程通行做法即为按同一点处理。因此：</p>
 * <pre>
 *   4490 <-> 4326            直接等同（不调用 GeoTools，仅改 SRID 标记）
 *   4490 <-> 3857            经 4326 中转：4490 = 4326 -> 3857
 *   4326 <-> 3857            直接调用 GeoTools（已验证与 GDAL 一致）
 * </pre>
 *
 * <p>若后续要求严密的 CGCS2000↔WGS84 七参数转换，应通过 {@code CRS.findMathTransform(src, dst, hints)}
 * 传入区域适用的 7 参数，或改用 PROJ/GDAL 命令行；接口不变，只换本类实现。</p>
 *
 * <p><b>禁止默认兜底</b>（设计风险 DR-04）：源坐标系未知时不许假设为 4490，
 * 必须抛出 2002 由上层要求人工指定。</p>
 *
 * @author 项目实施组
 */
@Component
public class TransformService {

    /** 默认存储坐标系（CGCS2000 地理坐标） */
    public static final int SRID_CGCS2000 = 4490;
    /** WGS84 地理坐标 */
    public static final int SRID_WGS84 = 4326;
    /** Web 墨卡托 */
    public static final int SRID_WEB_MERCATOR = 3857;

    /** 地理坐标系集合：彼此之间视为等同（差异在厘米级） */
    private static final java.util.Set<Integer> GEOGRAPHIC_SRIDS =
            java.util.Set.of(SRID_CGCS2000, SRID_WGS84);

    private final GeometryFactory geometryFactory = new GeometryFactory();

    /**
     * 图层坐标转换。
     *
     * <p>返回新图层，不修改入参；要素属性原样保留。</p>
     *
     * @param layer      源图层
     * @param targetWkid 目标坐标系
     * @return 转换后的新图层
     * @throws SpatialException 转换失败或坐标系未知
     */
    public SpatialLayer transform(SpatialLayer layer, int targetWkid) throws SpatialException {
        if (layer == null) {
            throw new SpatialException(GisErrorCode.PARAM_MISSING, "图层数据不能为空");
        }
        if (layer.getSrid() <= 0) {
            // DR-04：禁止把未知坐标系当 4490 处理
            throw new SpatialException(GisErrorCode.CRS_RECOGNIZE_FAILED,
                    "源图层坐标系未知，请手动指定后再转换");
        }
        if (layer.getSrid() == targetWkid) {
            return layer;
        }

        SpatialLayer target = new SpatialLayer();
        target.setLayerName(layer.getLayerName());
        target.setSrid(targetWkid);
        target.setGeometryType(layer.getGeometryType());
        target.setFields(new ArrayList<>(layer.getFields()));
        target.setEncoding(layer.getEncoding());

        List<SpatialFeature> converted = new ArrayList<>();
        for (SpatialFeature feature : layer.getFeatures()) {
            SpatialFeature item = new SpatialFeature();
            item.setFeatureUuid(feature.getFeatureUuid());
            item.setProperties(new LinkedHashMap<>(feature.getProperties()));
            Geometry source = feature.getGeometry();
            if (source == null || source.isEmpty()) {
                item.setGeometry(source);
            } else {
                try {
                    Geometry geom = transformGeometry(source, layer.getSrid(), targetWkid);
                    geom.setSRID(targetWkid);
                    item.setGeometry(geom);
                } catch (RuntimeException e) {
                    throw new SpatialException(GisErrorCode.CRS_MISMATCH,
                            "坐标转换失败（" + layer.getSrid() + " -> " + targetWkid + "）：" + e.getMessage(), e);
                }
            }
            converted.add(item);
        }
        converted.forEach(target::addFeature);

        if (target.getGeometryType() == GeometryType.GEOMETRY) {
            target.setGeometryType(inferType(converted));
        }
        return target;
    }

    /**
     * 单几何坐标转换，按"地理坐标系等同 + 4326 中转"策略路由。
     *
     * @param geom   源几何
     * @param source 源坐标系
     * @param target 目标坐标系
     * @return 转换后的新几何
     */
    public Geometry transformGeometry(Geometry geom, int source, int target) {
        if (source == target) {
            Geometry copy = geom.copy();
            copy.setSRID(target);
            return copy;
        }

        // 1) 地理坐标系之间：视为等同，仅重新标记 SRID（差异厘米级，见类注释）
        if (GEOGRAPHIC_SRIDS.contains(source) && GEOGRAPHIC_SRIDS.contains(target)) {
            Geometry copy = geom.copy();
            copy.setSRID(target);
            return copy;
        }

        // 2) 4490 <-> 3857：经 4326 中转（4490 等同 4326，再走 GeoTools 投影变换）
        int from = GEOGRAPHIC_SRIDS.contains(source) ? SRID_WGS84 : source;
        int to = GEOGRAPHIC_SRIDS.contains(target) ? SRID_WGS84 : target;
        if (from == to) {
            Geometry copy = geom.copy();
            copy.setSRID(target);
            return copy;
        }
        return CrsUtil.transform(geom, from, to);
    }

    /**
     * 坐标是否为合法经纬度范围（用于入库前的坐标越界校验）。
     *
     * @param lng 经度
     * @param lat 纬度
     * @return true 表示在合法范围内
     */
    public boolean isValidLonLat(double lng, double lat) {
        return lng >= -180 && lng <= 180 && lat >= -90 && lat <= 90;
    }

    /**
     * 几何坐标是否越界（4490/4326 地理坐标口径）。
     *
     * @param geometry 几何
     * @return true 表示存在越界坐标
     */
    public boolean isOutOfBounds(Geometry geometry) {
        if (geometry == null || geometry.isEmpty()) {
            return false;
        }
        Coordinate[] coords = geometry.getCoordinates();
        for (Coordinate c : coords) {
            if (!isValidLonLat(c.x, c.y)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 按首个非空几何推断类型。
     *
     * @param features 要素列表
     * @return 几何类型
     */
    private GeometryType inferType(List<SpatialFeature> features) {
        for (SpatialFeature f : features) {
            Geometry g = f.getGeometry();
            if (g != null && !g.isEmpty() && !(g instanceof GeometryCollection)) {
                try {
                    return GeometryType.valueOf(g.getGeometryType().toUpperCase(java.util.Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    return GeometryType.GEOMETRY;
                }
            }
        }
        return GeometryType.GEOMETRY;
    }
}
