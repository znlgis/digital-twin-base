package com.ruoyi.emg.plot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.domain.enums.EmgPlotType;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 几何校验测试（详设 V1.0 §4.1 表 4-2、代码 4-1）。
 *
 * <p>逐条覆盖表 4-2 的约束：点 1 个节点、线 2 个、折线 3 个、面 4 个且首尾闭合、
 * 面积不为零；另外覆盖 4490 坐标系与坐标范围。校验失败必须是 6115 并带可定位原因，
 * 几何类型与图形类型不匹配也算非法几何（例如 ICON 传 Polygon）。</p>
 *
 * @author 项目实施组
 */
class EmgPlotGeoJsonValidatorTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final EmgPlotGeoJsonValidator validator = new EmgPlotGeoJsonValidator(objectMapper);

    @Test
    @DisplayName("ICON/TEXT 使用 Point，规范化后去掉 srid 等非标准成员")
    void point_ok() throws Exception {
        String normalized = validator.validate(EmgPlotType.ICON,
                node("{\"type\":\"Point\",\"coordinates\":[116.397,39.908],\"srid\":4490}"));
        JsonNode result = objectMapper.readTree(normalized);
        assertThat(result.path("type").asText()).isEqualTo("Point");
        assertThat(result.has("srid")).isFalse();

        assertThat(validator.validate(EmgPlotType.TEXT,
                node("{\"type\":\"Point\",\"coordinates\":[116.397,39.908]}"))).contains("Point");
    }

    @Test
    @DisplayName("坐标系不是 4490 时返回 6115")
    void srid_must_be_4490() {
        assertThatThrownBy(() -> validator.validate(EmgPlotType.ICON,
                node("{\"type\":\"Point\",\"coordinates\":[116.397,39.908],\"srid\":4326}")))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLOT_GEOMETRY_INVALID);
    }

    @Test
    @DisplayName("几何类型与图形类型不匹配返回 6115")
    void type_mismatch() {
        assertThatThrownBy(() -> validator.validate(EmgPlotType.ICON,
                node("{\"type\":\"LineString\",\"coordinates\":[[116.397,39.908],[116.4,39.9]]}")))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLOT_GEOMETRY_INVALID);
    }

    @Test
    @DisplayName("LINE 至少 2 个节点、POLY 至少 3 个节点")
    void line_min_points() {
        assertThatThrownBy(() -> validator.validate(EmgPlotType.LINE,
                node("{\"type\":\"LineString\",\"coordinates\":[[116.397,39.908]]}")))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLOT_GEOMETRY_INVALID);
        assertThatThrownBy(() -> validator.validate(EmgPlotType.POLY,
                node("{\"type\":\"LineString\",\"coordinates\":[[116.397,39.908],[116.4,39.9]]}")))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLOT_GEOMETRY_INVALID);
        assertThat(validator.validate(EmgPlotType.POLY,
                node("{\"type\":\"LineString\",\"coordinates\":[[116.397,39.908],[116.4,39.9],[116.41,39.91]]}")))
                .contains("LineString");
    }

    @Test
    @DisplayName("AREA 必须闭合且面积非零")
    void area_rules() {
        assertThatThrownBy(() -> validator.validate(EmgPlotType.AREA,
                node("{\"type\":\"Polygon\",\"coordinates\":[[[116.4,39.9],[116.5,39.9],"
                        + "[116.5,40.0],[116.4,40.0]]]}")))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLOT_GEOMETRY_INVALID);

        assertThatThrownBy(() -> validator.validate(EmgPlotType.AREA,
                node("{\"type\":\"Polygon\",\"coordinates\":[[[116.4,39.9],[116.5,39.9],"
                        + "[116.4,39.9],[116.4,39.9],[116.4,39.9]]]}")))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLOT_GEOMETRY_INVALID);

        assertThat(validator.validate(EmgPlotType.AREA,
                node("{\"type\":\"Polygon\",\"coordinates\":[[[116.4,39.9],[116.5,39.9],"
                        + "[116.5,40.0],[116.4,40.0],[116.4,39.9]]]}")))
                .contains("Polygon");
    }

    @Test
    @DisplayName("坐标越界与非数值返回 6115")
    void coordinate_range() {
        assertThatThrownBy(() -> validator.validate(EmgPlotType.ICON,
                node("{\"type\":\"Point\",\"coordinates\":[200.0,39.908]}")))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLOT_GEOMETRY_INVALID);
        assertThatThrownBy(() -> validator.validate(EmgPlotType.ICON,
                node("{\"type\":\"Point\",\"coordinates\":[\"a\",39.908]}")))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLOT_GEOMETRY_INVALID);
    }

    @Test
    @DisplayName("空几何或缺少 coordinates 返回 6115")
    void empty_geometry() {
        assertThatThrownBy(() -> validator.validate(EmgPlotType.ICON, null))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLOT_GEOMETRY_INVALID);
        assertThatThrownBy(() -> validator.validate(EmgPlotType.ICON, node("{\"type\":\"Point\"}")))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLOT_GEOMETRY_INVALID);
    }

    private JsonNode node(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
