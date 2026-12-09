package com.ruoyi.gis.search;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 检索安全与白名单校验（§9.5 空间接口安全）。
 *
 * <p>§9.5 明确：「空间接口的特有风险是 SQL 注入与几何文本攻击。
 * 二者都通过白名单加参数绑定解决，<b>不依赖转义</b>」。</p>
 *
 * <p>本测试只验证纯校验逻辑（不连数据库）：
 * 表名白名单、WKT 校验、条件拼接的操作符白名单。</p>
 *
 * @author 项目实施组
 */
class SearchValidationTest {

    private final SearchService searchService = new SearchService(null);
    private final SpatialSearchService spatialSearchService =
            new SpatialSearchService(searchService);

    @Test
    @DisplayName("P401-1 表名白名单：正常表名通过") 
    void validIdentifierPasses() {
        searchService.assertIdentifier("lyr_import_test_poi_20261209");
        searchService.assertIdentifier("gis_layer");
        assertThat(true).isTrue();
    }

    @Test
    @DisplayName("P401-2 表名白名单：注入串被拒（§9.5 不依赖转义）")
    void injectionIdentifierRejected() {
        assertThatThrownBy(() -> searchService.assertIdentifier("lyr; DROP TABLE gis_layer; --"))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_INVALID));
        assertThatThrownBy(() -> searchService.assertIdentifier("table name with space"))
                .isInstanceOf(GisBizException.class);
        assertThatThrownBy(() -> searchService.assertIdentifier("UPPERCASE"))
                .isInstanceOf(GisBizException.class);
        assertThatThrownBy(() -> searchService.assertIdentifier(null))
                .isInstanceOf(GisBizException.class);
    }

    @Test
    @DisplayName("P401-3 WKT 校验：合法几何通过并规范化")
    void validWktAccepted() {
        String out = spatialSearchService.validateWkt("POINT (113.12 23.02)");
        assertThat(out).contains("POINT");
        String poly = spatialSearchService.validateWkt(
                "POLYGON ((113 23, 113.1 23, 113.1 23.1, 113 23))");
        assertThat(poly).contains("POLYGON");
    }

    @Test
    @DisplayName("P401-4 WKT 校验：注入内容不会进入 SQL（几何文本攻击防护）")
    void injectionWktNeutralized() {
        // 完全不是几何的注入串 → 抛异常
        assertThatThrownBy(() -> spatialSearchService.validateWkt("DROP TABLE gis_layer; --"))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.GEOMETRY_FORMAT_INVALID));

        // 几何后跟注入串：JTS 只解析出合法部分，尾部垃圾被丢弃。
        // 实测 "POINT (1 2)); DROP TABLE x; --" → "POINT (1 2)"。
        //
        // 安全性质是「转成规范 WKT 后再下发」，而不是「必须抛异常」：
        // 注入内容永远不会进入 SQL，这才是 §9.5 要保证的东西。
        String out = spatialSearchService.validateWkt("POINT (1 2)); DROP TABLE x; --");
        assertThat(out).isEqualTo("POINT (1 2)");
        assertThat(out).doesNotContain("DROP");
        assertThat(out).doesNotContain("--");
        assertThat(out).doesNotContain(";");
    }

    @Test
    @DisplayName("P401-5 WKT 校验：空几何被拒（2010）")
    void emptyWktRejected() {
        assertThatThrownBy(() -> spatialSearchService.validateWkt("POINT EMPTY"))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.GEOMETRY_EMPTY_OR_OUT_OF_BOUNDS));
        assertThatThrownBy(() -> spatialSearchService.validateWkt("   "))
                .isInstanceOf(GisBizException.class);
    }

    @Test
    @DisplayName("P401-6 GeoJSON 几何也可接受（转为 WKT）")
    void geoJsonAccepted() {
        String out = spatialSearchService.validateWkt(
                "{\"type\":\"Point\",\"coordinates\":[113.12,23.02]}");
        assertThat(out).contains("POINT");
    }

    @Test
    @DisplayName("P401-7 条件拼接：非法字段名被拒")
    void invalidConditionFieldRejected() {
        StringBuilder sql = new StringBuilder("select 1 where 1=1");
        List<Object> params = new java.util.ArrayList<>();
        assertThatThrownBy(() -> spatialSearchService.buildConditions(sql, params,
                List.of(Map.of("field", "name; DROP TABLE x", "op", "eq", "value", "a"))))
                .isInstanceOf(GisBizException.class);
    }

    @Test
    @DisplayName("P401-8 条件拼接：非法操作符被拒")
    void invalidOperatorRejected() {
        StringBuilder sql = new StringBuilder("select 1 where 1=1");
        List<Object> params = new java.util.ArrayList<>();
        assertThatThrownBy(() -> spatialSearchService.buildConditions(sql, params,
                List.of(Map.of("field", "name", "op", "union", "value", "a"))))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.ENUM_INVALID));
    }

    @Test
    @DisplayName("P401-9 条件拼接：合法条件生成参数绑定 SQL")
    void validConditionBuildsBoundSql() {
        StringBuilder sql = new StringBuilder("select 1 where 1=1");
        List<Object> params = new java.util.ArrayList<>();
        spatialSearchService.buildConditions(sql, params,
                List.of(Map.of("field", "name", "op", "eq", "value", "测试")));
        assertThat(sql.toString()).contains("props->>?");
        assertThat(sql.toString()).doesNotContain("测试");
        assertThat(params).contains("name", "测试");
    }
}
