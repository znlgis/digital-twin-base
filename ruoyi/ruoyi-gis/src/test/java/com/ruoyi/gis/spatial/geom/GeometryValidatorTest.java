package com.ruoyi.gis.spatial.geom;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.io.WKTReader;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 几何质量校验验证（§4.7 表 4-7）。
 *
 * <p>八条规则分两级：阻断（空几何、坐标越界、类型不符）拒绝入库；
 * 警告（自相交、环未闭合、重复点、零长度线、精度异常）自动修复并计数。</p>
 *
 * @author 项目实施组
 */
class GeometryValidatorTest {

    private final GeometryValidator validator = new GeometryValidator();
    private final GeometryFactory factory = new GeometryFactory();

    /**
     * 构造校验结果容器。
     *
     * @return 结果
     */
    private GeometryValidator.ValidationResult result() {
        return new GeometryValidator.ValidationResult();
    }

    @Test
    @DisplayName("P306-1 空几何 → 阻断（2010），不修复")
    void emptyGeometryBlocked() {
        GeometryValidator.ValidationResult r = result();
        Geometry out = validator.validateOne(null, "POINT", 0, r);
        assertThat(out).isNull();
        assertThat(r.isPassed()).isFalse();
        assertThat(r.getBlockingCount()).isEqualTo(1);
        assertThat(r.getIssues().get(0).getCode()).isEqualTo(2010);
    }

    @Test
    @DisplayName("P306-2 坐标越界 → 阻断（2010）：4490 下经纬度超出国境")
    void outOfBoundsBlocked() throws Exception {
        // 经度 200 明显越界
        Geometry g = new WKTReader().read("POINT (200 30)");
        GeometryValidator.ValidationResult r = result();
        Geometry out = validator.validateOne(g, "POINT", 0, r);
        assertThat(out).isNull();
        assertThat(r.isPassed()).isFalse();
        assertThat(r.getIssues().get(0).getRule()).isEqualTo("OUT_OF_BOUNDS");
    }

    @Test
    @DisplayName("P306-3 几何类型不符 → 阻断（2004）")
    void typeMismatchBlocked() throws Exception {
        Geometry g = new WKTReader().read("POLYGON ((113 23, 113.1 23, 113.1 23.1, 113 23))");
        GeometryValidator.ValidationResult r = result();
        Geometry out = validator.validateOne(g, "POINT", 0, r);
        assertThat(out).isNull();
        assertThat(r.getIssues().get(0).getRule()).isEqualTo("TYPE_MISMATCH");
    }

    @Test
    @DisplayName("P306-4 多重几何与单体几何视为匹配（MULTIPOLYGON vs POLYGON）")
    void multiGeometryMatchesSingle() throws Exception {
        Geometry g = new WKTReader().read(
                "POLYGON ((113 23, 113.1 23, 113.1 23.1, 113 23.1, 113 23))");
        GeometryValidator.ValidationResult r = result();
        Geometry out = validator.validateOne(g, "MULTIPOLYGON", 0, r);
        assertThat(out).as("类型兼容，不应被阻断").isNotNull();
        assertThat(r.getBlockingCount()).isZero();
    }

    @Test
    @DisplayName("P306-5 环闭合校验：JTS 构造期即强制闭合，本规则属防御性检查")
    void unclosedRingIsDefensiveCheck() {
        // 重要发现：JTS 的 LinearRing 构造器<b>强制校验闭合</b>
        //（LinearRing.validateConstruction 抛
        //  "Points of LinearRing do not form a closed linestring"），
        // 因此任何通过 JTS 公开 API 构造出来的 Polygon，环<b>必然闭合</b>。
        // 也就是说本规则在"已解析为 JTS 几何"这条路径上不可能被触发。
        //
        // 它仍有存在价值：§4.7 表 4-7 列出该规则，是为了覆盖
        // "外部格式（SHP/GeoJSON）读入的原始坐标在转成 JTS 之前就缺尾点"的场景，
        // 以及为将来接入其它几何库预留。故实现保留为防御性检查，此处验证其不误报。
        Geometry valid = factory.createPolygon(new Coordinate[]{
                new Coordinate(113.0, 23.0),
                new Coordinate(113.1, 23.0),
                new Coordinate(113.1, 23.1),
                new Coordinate(113.0, 23.1),
                new Coordinate(113.0, 23.0)
        });
        assertThat(validator.hasUnclosedRing(valid))
                .as("合法多边形不应被误判为未闭合").isFalse();
        // 修复操作应是幂等的（对已闭合几何无副作用）
        Geometry after = validator.closeRings(valid);
        assertThat(after.getNumPoints()).isEqualTo(valid.getNumPoints());
        assertThat(validator.hasUnclosedRing(after)).isFalse();
    }

    @Test
    @DisplayName("P306-6 重复点 → 警告并删除")
    void duplicatePointsRepaired() throws Exception {
        // 连续重复点 (113.05 23.05)
        Geometry g = new WKTReader().read(
                "LINESTRING (113 23, 113.05 23.05, 113.05 23.05, 113.1 23.1)");
        assertThat(validator.hasDuplicatePoints(g)).isTrue();
        GeometryValidator.ValidationResult r = result();
        Geometry out = validator.validateOne(g, "LINESTRING", 0, r);
        assertThat(out).isNotNull();
        assertThat(out.getNumPoints()).as("重复点应被删除").isEqualTo(3);
        assertThat(r.getRepairedCount()).isGreaterThan(0);
    }

    @Test
    @DisplayName("P306-7 零长度线 → 警告并删除该要素")
    void zeroLengthLineRemoved() throws Exception {
        // 极短线段（远小于 0.001 米，用小数度模拟）
        Geometry g = new WKTReader().read("LINESTRING (113.0 23.0, 113.0 23.0)");
        GeometryValidator.ValidationResult r = result();
        Geometry out = validator.validateOne(g, "LINESTRING", 0, r);
        assertThat(out).as("零长度线应被删除").isNull();
        assertThat(r.getRemovedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("P306-8 自相交面 → 警告并用 buffer(0) 修复")
    void selfIntersectionRepaired() throws Exception {
        // 蝴蝶结形（自相交）
        Geometry g = new WKTReader().read(
                "POLYGON ((113 23, 113.1 23.1, 113.1 23, 113 23.1, 113 23))");
        assertThat(g.isValid()).as("构造的几何应确实自相交").isFalse();
        GeometryValidator.ValidationResult r = result();
        Geometry out = validator.validateOne(g, "POLYGON", 0, r);
        assertThat(out).isNotNull();
        assertThat(out.isValid()).as("修复后应有效").isTrue();
        assertThat(r.getRepairedCount()).isGreaterThan(0);
    }

    @Test
    @DisplayName("P306-9 坐标精度超过 8 位 → 警告并归一")
    void excessPrecisionNormalized() throws Exception {
        Geometry g = new WKTReader().read("POINT (113.123456789012 23.123456789012)");
        assertThat(validator.hasExcessPrecision(g)).isTrue();
        GeometryValidator.ValidationResult r = result();
        Geometry out = validator.validateOne(g, "POINT", 0, r);
        assertThat(out).isNotNull();
        double x = out.getCoordinate().x;
        String s = java.math.BigDecimal.valueOf(x).stripTrailingZeros().toPlainString();
        int dot = s.indexOf('.');
        int places = dot < 0 ? 0 : s.length() - dot - 1;
        assertThat(places).as("归一后小数位应 <= 8").isLessThanOrEqualTo(8);
    }

    @Test
    @DisplayName("P306-10 批量校验：混合数据统计正确")
    void batchValidationStats() throws Exception {
        List<Geometry> list = new ArrayList<>();
        list.add(new WKTReader().read("POINT (113 23)"));            // 正常
        list.add(null);                                              // 空几何（阻断）
        list.add(new WKTReader().read("POINT (200 30)"));            // 越界（阻断）
        GeometryValidator.ValidationResult r = validator.validate(list, null);
        assertThat(r.getTotal()).isEqualTo(3);
        assertThat(r.getBlockingCount()).isEqualTo(2);
        assertThat(r.isPassed()).isFalse();
    }
}