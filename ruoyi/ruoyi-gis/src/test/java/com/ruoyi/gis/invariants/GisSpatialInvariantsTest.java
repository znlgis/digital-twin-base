package com.ruoyi.gis.invariants;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.spatial.FeatureUuidNormalizer;
import com.ruoyi.gis.spatial.FormatDetector;
import com.ruoyi.gis.spatial.crs.CoordinateRangeStrategy;
import com.ruoyi.gis.spatial.crs.CrsInferenceResult;
import com.ruoyi.gis.spatial.geom.GeometryValidator;
import com.ruoyi.gis.spatial.model.AttributeFilter;
import com.ruoyi.gis.spatial.model.Envelope;
import com.ruoyi.gis.spatial.model.FormatType;
import com.ruoyi.gis.spatial.model.SpatialFeature;
import com.ruoyi.gis.spatial.model.SpatialLayer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * GIS 空间底座不变量（invariants 包）。
 *
 * <p>与既有专项测试互补：这里只断言「一旦被回退就会静默出错」的行为点，
 * 每条断言都对应 scripts/invariants/mutation/gis-*.json 里的一条变异。</p>
 */
@DisplayName("GIS 空间底座不变量")
class GisSpatialInvariantsTest {

    private final GeometryFactory factory = new GeometryFactory();

    @Test
    @DisplayName("格式探测：JDBC PostgreSQL 连接串识别为 POSTGIS")
    void formatDetectorRecognizesPostgisConnection() {
        assertThat(FormatDetector.detect("jdbc:postgresql://127.0.0.1:5432/gis"))
                .isEqualTo(FormatType.POSTGIS);
        assertThat(FormatDetector.detect("postgis:public.gis_layer"))
                .isEqualTo(FormatType.POSTGIS);
    }

    @Test
    @DisplayName("格式探测：扩展名大小写不敏感（A.SHP 仍是 SHP）")
    void formatDetectorIsCaseInsensitive() {
        assertThat(FormatDetector.detect("/data/SAMPLE.SHP")).isEqualTo(FormatType.SHP);
        assertThat(FormatDetector.detect("/data/SAMPLE.GeoJSON")).isEqualTo(FormatType.GEOJSON);
    }

    @Test
    @DisplayName("格式探测：GeoPackage 不被漏判")
    void formatDetectorRecognizesGeoPackage() {
        assertThat(FormatDetector.detect("/data/a.gpkg")).isEqualTo(FormatType.GEOPACKAGE);
    }

    @Test
    @DisplayName("要素标识归一化：原始 ID 保留到 source_id 属性")
    void featureUuidKeepsOriginalSourceId() {
        SpatialFeature feature = new SpatialFeature("sample_poi.1", null, new LinkedHashMap<>());
        SpatialLayer layer = new SpatialLayer();
        layer.addFeature(feature);

        int generated = FeatureUuidNormalizer.normalize(layer);

        assertThat(generated).isEqualTo(1);
        assertThat(FeatureUuidNormalizer.isUuid(feature.getFeatureUuid())).isTrue();
        assertThat(feature.getProperties().get("source_id"))
                .as("原始 ID 必须留痕，便于重复导入比对")
                .isEqualTo("sample_poi.1");
    }

    @Test
    @DisplayName("要素标识归一化：已是合法 UUID 时保持稳定（重复导入主键不变）")
    void featureUuidKeepsExistingUuid() {
        String uuid = UUID.randomUUID().toString();
        SpatialFeature feature = new SpatialFeature(uuid, null, new LinkedHashMap<>());
        SpatialLayer layer = new SpatialLayer();
        layer.addFeature(feature);

        assertThat(FeatureUuidNormalizer.normalize(layer)).isZero();
        assertThat(feature.getFeatureUuid()).isEqualTo(uuid);
    }

    @Test
    @DisplayName("范围：仅四值全零才算空范围")
    void envelopeEmptyOnlyWhenAllZero() {
        assertThat(new Envelope().isEmpty()).isTrue();
        assertThat(new Envelope(1, 0, 0, 0).isEmpty()).isFalse();
        assertThat(new Envelope(0, 1, 0, 0).isEmpty()).isFalse();
    }

    @Test
    @DisplayName("范围合并：取最小外接矩形")
    void envelopeUnionTakesMinMax() {
        Envelope merged = new Envelope(1, 2, 3, 4).union(new Envelope(0, 5, 2, 6));
        assertThat(merged.getMinX()).isEqualTo(0.0);
        assertThat(merged.getMinY()).isEqualTo(2.0);
        assertThat(merged.getMaxX()).isEqualTo(3.0);
        assertThat(merged.getMaxY()).isEqualTo(6.0);
    }

    @Test
    @DisplayName("属性过滤：加入条件后不再是空条件")
    void attributeFilterEmptyReflectsConditions() {
        AttributeFilter filter = new AttributeFilter();
        assertThat(filter.isEmpty()).isTrue();
        filter.add("name", AttributeFilter.Operator.EQ, "祖庙");
        assertThat(filter.isEmpty()).isFalse();
        assertThat(filter.getConditions()).hasSize(1);
    }

    @Test
    @DisplayName("几何校验：NaN 坐标按越界阻断（不能被比较运算放过）")
    void geometryValidatorBlocksNaNCoordinate() {
        Geometry nanPoint = factory.createPoint(new Coordinate(Double.NaN, 23.0));
        GeometryValidator.ValidationResult result = new GeometryValidator.ValidationResult();

        Geometry out = new GeometryValidator().validateOne(nanPoint, "POINT", 0, result);

        assertThat(out).isNull();
        assertThat(result.getBlockingCount()).isEqualTo(1);
        assertThat(result.getIssues().get(0).getRule()).isEqualTo("OUT_OF_BOUNDS");
    }

    @Test
    @DisplayName("几何校验：南边界（纬度 < 3）同样算越界")
    void geometryValidatorBlocksLowerLatitude() {
        Geometry south = factory.createPoint(new Coordinate(113.0, 1.0));
        GeometryValidator.ValidationResult result = new GeometryValidator.ValidationResult();

        Geometry out = new GeometryValidator().validateOne(south, "POINT", 0, result);

        assertThat(out).isNull();
        assertThat(result.getIssues().get(0).getRule()).isEqualTo("OUT_OF_BOUNDS");
    }

    @Test
    @DisplayName("几何校验：批量结果回写（阻断要素置空，供调用方删除）")
    void geometryValidatorBatchWritesBackBlockedAsNull() {
        List<Geometry> list = new ArrayList<>();
        list.add(factory.createPoint(new Coordinate(113.0, 23.0)));
        list.add(factory.createPoint(new Coordinate(200.0, 30.0)));

        GeometryValidator.ValidationResult result = new GeometryValidator().validate(list, null);

        assertThat(result.getBlockingCount()).isEqualTo(1);
        assertThat(list.get(0)).as("合法要素保留").isNotNull();
        assertThat(list.get(1)).as("阻断要素必须回写为 null，否则会被当合法数据入库").isNull();
    }

    @Test
    @DisplayName("坐标范围推断：超出中国国境不判 4490（避免静默兜底）")
    void coordinateRangeRejectsOutsideChina() {
        SpatialLayer layer = new SpatialLayer();
        layer.setBbox(new Envelope(113.0, 23.0, 150.0, 25.0));

        assertThat(new CoordinateRangeStrategy().tryInfer(layer, null)).isNull();
    }

    @Test
    @DisplayName("坐标范围推断：Web 墨卡托特征区间判 3857")
    void coordinateRangeInfersWebMercator() {
        SpatialLayer layer = new SpatialLayer();
        layer.setBbox(new Envelope(12592627.7777, 2635513.9780, 12592628.7777, 2635514.9780));

        CrsInferenceResult result = new CoordinateRangeStrategy().tryInfer(layer, null);

        assertThat(result).isNotNull();
        assertThat(result.getEpsg()).isEqualTo(3857);
    }

    @Test
    @DisplayName("坐标范围推断：带带号的高斯坐标映射到 CGCS2000 3 度带 EPSG")
    void coordinateRangeInfersGaussBand() {
        SpatialLayer layer = new SpatialLayer();
        layer.setBbox(new Envelope(26000000.0, 3000000.0, 26000001.0, 3000001.0));

        CrsInferenceResult result = new CoordinateRangeStrategy().tryInfer(layer, null);

        assertThat(result).isNotNull();
        assertThat(result.getEpsg()).as("26 带应为 EPSG:4514").isEqualTo(4514);
    }

    @Test
    @DisplayName("高斯带号映射：25—66 之外必须返回 null（不得给出伪 EPSG）")
    void epsgOfBandRejectsOutOfRangeBand() {
        assertThat(CoordinateRangeStrategy.epsgOfBand(24)).isNull();
        assertThat(CoordinateRangeStrategy.epsgOfBand(67)).isNull();
        assertThat(CoordinateRangeStrategy.epsgOfBand(25)).isEqualTo(4513);
    }
}