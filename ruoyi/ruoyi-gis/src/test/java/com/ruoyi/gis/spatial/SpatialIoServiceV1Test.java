package com.ruoyi.gis.spatial;

import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.spatial.impl.OguLayerConverter;
import com.ruoyi.gis.spatial.impl.TransformService;
import com.ruoyi.gis.spatial.impl.OguSpatialIoServiceImpl;
import com.ruoyi.gis.spatial.model.FormatType;
import com.ruoyi.gis.spatial.model.GeometryType;
import com.ruoyi.gis.spatial.model.ReadRequest;
import com.ruoyi.gis.spatial.model.SpatialFeature;
import com.ruoyi.gis.spatial.model.SpatialLayer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * V1 技术验证：OGU4J 在 Spring Boot 3.5.16 + JDK 17 下的编译与运行。
 *
 * <p>验证口径（解决方案 §3.8 表 3-11）：在 RuoYi 工程内引入 OGU4J，
 * <b>实现一个 SHP 读取接口并跑通</b>。本测试即该验收的可执行形式：
 * 读取真实 SHP（CGCS2000 / EPSG:4490、含中文属性），断言字段、几何与属性正确。</p>
 *
 * <p>不通过时的应对：降级为 GeoTools 原生实现，OGU4J 仅作参考。
 * 本测试失败即触发该降级决策，不得带病进入 P1。</p>
 *
 * @author 项目实施组
 */
class SpatialIoServiceV1Test {

    private static final String SHP_NAME = "sample_poi.shp";

    private static SpatialIoService service;
    private static Path shpPath;

    @BeforeAll
    static void setUp() throws URISyntaxException {
        service = new OguSpatialIoServiceImpl(new OguLayerConverter(), new TransformService(), new EncodingDetector(), new ShpEncodingStager());
        var url = SpatialIoServiceV1Test.class.getClassLoader().getResource("spatial/" + SHP_NAME);
        assertThat(url).as("测试数据 %s 必须存在于 src/test/resources/spatial/", SHP_NAME).isNotNull();
        shpPath = Paths.get(url.toURI());
    }

    @Test
    @DisplayName("V1-1 读取真实 SHP：要素数、坐标系、字段类型正确")
    void readShp_shouldReturnLayerWithCorrectShape() throws Exception {
        assertThat(Files.exists(shpPath)).isTrue();

        SpatialLayer layer = service.read(ReadRequest.ofFile(shpPath.toString()));

        assertThat(layer).isNotNull();
        // 3 个点要素
        assertThat(layer.size()).isEqualTo(3);
        // 坐标系：CGCS2000 地理坐标
        assertThat(layer.getSrid()).isEqualTo(4490);
        // 几何类型：点
        assertThat(layer.getGeometryType()).isEqualTo(GeometryType.POINT);
        // 字段：至少包含 name / category / population（SHP 字段名截断为 10 字符内）
        assertThat(layer.getFields()).isNotEmpty();
        assertThat(layer.getFields())
                .extracting(f -> f.getName().toLowerCase())
                .contains("name", "category");
        // 外接矩形落在佛山范围内（经度 113.1 左右、纬度 23.0 左右）
        assertThat(layer.getBbox()).isNotNull();
        assertThat(layer.getBbox().getMinX()).isBetween(112.9, 113.3);
        assertThat(layer.getBbox().getMaxY()).isBetween(22.9, 23.1);
    }

    @Test
    @DisplayName("V1-2 读取真实 SHP：几何为 JTS 类型且属性非空")
    void readShp_shouldProduceJtsGeometryAndProperties() throws Exception {
        SpatialLayer layer = service.read(ReadRequest.ofFile(shpPath.toString()));

        List<SpatialFeature> features = layer.getFeatures();
        assertThat(features).hasSize(3);

        for (SpatialFeature feature : features) {
            // 模型边界：几何必须是 JTS 类型，不是 OGU4J 封装类型
            assertThat(feature.getGeometry())
                    .as("几何必须解析为 JTS Geometry")
                    .isNotNull()
                    .isInstanceOf(org.locationtech.jts.geom.Geometry.class);
            assertThat(feature.getGeometry().isEmpty()).isFalse();
            assertThat(feature.getGeometry().getSRID()).isEqualTo(4490);

            Map<String, Object> props = feature.getProperties();
            assertThat(props).isNotEmpty();
        }
    }

    @Test
    @DisplayName("V1-3 空路径应抛参数缺失错误码 1004")
    void readShp_withBlankPath_shouldThrowParamMissing() {
        SpatialException ex = assertThrows(SpatialException.class,
                () -> service.read(ReadRequest.ofFile("  ")));
        assertThat(ex.getErrorCode()).isEqualTo(GisErrorCode.PARAM_MISSING);
    }

    @Test
    @DisplayName("V1-4 不支持的扩展名应抛 1002")
    void readShp_withUnsupportedExtension_shouldThrowUnsupportedFormat() {
        SpatialException ex = assertThrows(SpatialException.class,
                () -> service.read(ReadRequest.ofFile("/data/x.dwg")));
        assertThat(ex.getErrorCode()).isEqualTo(GisErrorCode.UNSUPPORTED_FORMAT);
    }

    @Test
    @DisplayName("V1-5 格式探测：SHP / GeoJSON / PostGIS 正确识别")
    void formatDetector_shouldRecognizeFormats() {
        assertThat(FormatDetector.detect("/data/a.zip")).isEqualTo(FormatType.SHP);
        assertThat(FormatDetector.detect("/data/a.shp")).isEqualTo(FormatType.SHP);
        assertThat(FormatDetector.detect("/data/a.geojson")).isEqualTo(FormatType.GEOJSON);
        assertThat(FormatDetector.detect("jdbc:postgresql://x/y")).isEqualTo(FormatType.POSTGIS);
        assertThat(FormatDetector.detect("/data/a.unknown")).isEqualTo(FormatType.UNKNOWN);
    }
}
