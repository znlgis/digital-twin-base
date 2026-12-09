package com.ruoyi.gis.spatial;

import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.spatial.impl.OguLayerConverter;
import com.ruoyi.gis.spatial.impl.OguSpatialIoServiceImpl;
import com.ruoyi.gis.spatial.impl.TransformService;
import com.ruoyi.gis.spatial.model.GeometryType;
import com.ruoyi.gis.spatial.model.SpatialFeature;
import com.ruoyi.gis.spatial.model.SpatialLayer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * V2 技术验证：OGU4J 坐标系转换正确性。
 *
 * <p>验证口径（方案 §3.8 表 3-11）：取已知控制点的 CGCS2000(4490) 数据转 4326/3857，
 * 与权威工具比对误差。<b>验收阈值</b>：坐标误差 ≤ 1 米（方案 §12.1）。</p>
 *
 * <p>权威基准由 GDAL 3.13.3 `gdaltransform` 生成（本机实测）：</p>
 * <pre>
 *   4490 (113.1215, 23.0289) -> 3857 : (12592627.7777713, 2635513.97806171)
 *   4490 (113.1215, 23.0289) -> 4326 : (113.1215, 23.0289)   地理坐标系间差异可忽略
 * </pre>
 *
 * <p>不通过时的应对：改用 proj4/GDAL 命令行做坐标转换（方案 §3.8）。</p>
 *
 * @author 项目实施组
 */
class TransformServiceV2Test {

    private static final GeometryFactory GF = new GeometryFactory();
    private static TransformService transformService;
    private static SpatialIoService ioService;

    /** 控制点：佛山市禅城区，CGCS2000 经纬度 */
    private static final double LNG = 113.1215;
    private static final double LAT = 23.0289;

    /** GDAL 3.13.3 gdaltransform 基准：4490 -> 3857 */
    private static final double BASELINE_3857_X = 12592627.7777713;
    private static final double BASELINE_3857_Y = 2635513.97806171;

    @BeforeAll
    static void setUp() {
        transformService = new TransformService();
        ioService = new OguSpatialIoServiceImpl(new OguLayerConverter(), transformService, new EncodingDetector(), new ShpEncodingStager());
    }

    /** 构造单点图层 */
    private SpatialLayer pointLayer(double lng, double lat, int srid) {
        Point point = GF.createPoint(new Coordinate(lng, lat));
        point.setSRID(srid);
        SpatialFeature feature = new SpatialFeature("f-1", point, new java.util.LinkedHashMap<>());
        SpatialLayer layer = new SpatialLayer();
        layer.setLayerName("control-point");
        layer.setSrid(srid);
        layer.setGeometryType(GeometryType.POINT);
        layer.addFeature(feature);
        return layer;
    }

    @Test
    @DisplayName("V2-1 4490 -> 3857 与 GDAL 基准误差 ≤ 1 米")
    void transform4490To3857_matchesGdalBaseline() throws Exception {
        SpatialLayer result = transformService.transform(pointLayer(LNG, LAT, 4490), 3857);

        assertThat(result.getSrid()).isEqualTo(3857);
        Geometry geom = result.getFeatures().get(0).getGeometry();
        assertThat(geom.getSRID()).isEqualTo(3857);

        Coordinate c = geom.getCoordinate();
        double dx = Math.abs(c.x - BASELINE_3857_X);
        double dy = Math.abs(c.y - BASELINE_3857_Y);
        double distance = Math.hypot(dx, dy);

        // 1 米误差阈值（方案 §12.1）
        assertThat(distance)
                .as("4490->3857 与 GDAL 基准偏差应在 1 米内，实际 %.4f 米 (dx=%.4f, dy=%.4f)", distance, dx, dy)
                .isLessThan(1.0);
    }

    @Test
    @DisplayName("V2-2 4490 -> 4326 经纬度基本不变（地理坐标系间差异可忽略）")
    void transform4490To4326_keepsLonLat() throws Exception {
        SpatialLayer result = transformService.transform(pointLayer(LNG, LAT, 4490), 4326);
        Coordinate c = result.getFeatures().get(0).getGeometry().getCoordinate();
        // 4490 与 4326 椭球差异在厘米级；按 0.00001 度（约 1 米）校验
        assertThat(c.x).isCloseTo(LNG, within(0.00001));
        assertThat(c.y).isCloseTo(LAT, within(0.00001));
    }

    @Test
    @DisplayName("V2-3 4490 -> 3857 -> 4490 往返误差 ≤ 1 米")
    void roundTrip4490To3857_shouldBeWithinOneMeter() throws Exception {
        SpatialLayer forward = transformService.transform(pointLayer(LNG, LAT, 4490), 3857);
        SpatialLayer back = transformService.transform(forward, 4490);

        Coordinate c = back.getFeatures().get(0).getGeometry().getCoordinate();
        // 换算成米：1 度纬度 ≈ 110574 米，1 度经度在 23°N ≈ 102470 米
        double dMeters = Math.hypot((c.x - LNG) * 102470, (c.y - LAT) * 110574);
        assertThat(dMeters).as("往返误差应在 1 米内，实际 %.4f 米", dMeters).isLessThan(1.0);
    }

    @Test
    @DisplayName("V2-4 源坐标系未知时抛 2002，禁止默认兜底（DR-04）")
    void transformWithUnknownSrid_shouldThrowCrsRecognizeFailed() {
        SpatialLayer layer = pointLayer(LNG, LAT, 0);
        SpatialException ex = assertThrows(SpatialException.class,
                () -> transformService.transform(layer, 3857));
        assertThat(ex.getErrorCode()).isEqualTo(GisErrorCode.CRS_RECOGNIZE_FAILED);
    }

    @Test
    @DisplayName("V2-5 同坐标系转换返回原图层，不重复计算")
    void transformToSameSrid_returnsSameLayer() throws Exception {
        SpatialLayer layer = pointLayer(LNG, LAT, 4490);
        assertThat(transformService.transform(layer, 4490)).isSameAs(layer);
    }

    @Test
    @DisplayName("V2-6 适配层接口委托转换服务（SpatialIoService.transform）")
    void adapterTransform_delegatesToService() throws Exception {
        SpatialLayer result = ioService.transform(pointLayer(LNG, LAT, 4490), 3857);
        assertThat(result.getSrid()).isEqualTo(3857);
        assertThat(result.getFeatures()).hasSize(1);
    }

    @Test
    @DisplayName("V2-7 坐标越界识别（入库前校验）")
    void outOfBoundsDetection() {
        assertThat(transformService.isValidLonLat(113.12, 23.02)).isTrue();
        assertThat(transformService.isValidLonLat(200.0, 23.02)).isFalse();
        assertThat(transformService.isValidLonLat(113.12, 95.0)).isFalse();

        Point bad = GF.createPoint(new Coordinate(200, 30));
        assertThat(transformService.isOutOfBounds(bad)).isTrue();
        Point good = GF.createPoint(new Coordinate(113.12, 23.02));
        assertThat(transformService.isOutOfBounds(good)).isFalse();
    }
}
