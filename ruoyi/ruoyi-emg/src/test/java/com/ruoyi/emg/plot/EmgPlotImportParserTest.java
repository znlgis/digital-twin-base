package com.ruoyi.emg.plot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 导入解析测试（API-E311，详设 §6.5 导入段）。
 *
 * <p>覆盖三种输入形态（plots 数组 / 顶层数组 / GeoJSON FeatureCollection）、
 * 缺少 plotId 时生成 UUID、结构层失败按条目收集并保留原始下标、
 * 以及非 JSON / 不支持的顶层结构返回 6106。</p>
 *
 * @author 项目实施组
 */
class EmgPlotImportParserTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final EmgPlotImportParser parser = new EmgPlotImportParser(objectMapper);

    @Test
    @DisplayName("plots 数组：解析出条目并保留原始下标")
    void parse_plots_array() {
        String json = "{\"plots\":["
                + "{\"plotId\":\"6f1c2a90-3b7d-4c55-9e21-000000000001\",\"plotType\":\"ICON\","
                + "\"geom\":{\"type\":\"Point\",\"coordinates\":[116.4,39.9]},\"zindex\":120},"
                + "{\"plotId\":\"6f1c2a90-3b7d-4c55-9e21-000000000002\",\"plotType\":\"TEXT\","
                + "\"geom\":{\"type\":\"Point\",\"coordinates\":[116.5,39.8]}}"
                + "]}";
        var result = parser.parse(bytes(json), "plots.json");
        assertThat(result.items()).hasSize(2);
        assertThat(result.failures()).isEmpty();
        assertThat(result.items().get(0).index()).isZero();
        assertThat(result.items().get(0).dto().plotType()).isEqualTo("ICON");
        assertThat(result.items().get(0).dto().zindex()).isEqualTo(120);
        assertThat(result.items().get(1).index()).isEqualTo(1);
    }

    @Test
    @DisplayName("顶层数组 + 缺少 plotId：服务端生成 UUID")
    void parse_array_without_plot_id() {
        String json = "[{\"plotType\":\"ICON\",\"geom\":{\"type\":\"Point\",\"coordinates\":[116.4,39.9]}}]";
        var result = parser.parse(bytes(json), "list.json");
        assertThat(result.items()).hasSize(1);
        assertThat(result.items().get(0).dto().plotId()).isNotNull();
    }

    @Test
    @DisplayName("GeoJSON FeatureCollection：properties 承载图形属性，geometry 作为几何")
    void parse_feature_collection() {
        String json = "{\"type\":\"FeatureCollection\",\"features\":["
                + "{\"type\":\"Feature\",\"properties\":{\"plotId\":\"6f1c2a90-3b7d-4c55-9e21-000000000003\","
                + "\"plotType\":\"AREA\",\"style\":{\"fill\":\"#F2A93B\"}},"
                + "\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[[[116.4,39.9],[116.5,39.9],"
                + "[116.5,40.0],[116.4,40.0],[116.4,39.9]]]}}"
                + "]}";
        var result = parser.parse(bytes(json), "features.geojson");
        assertThat(result.items()).hasSize(1);
        assertThat(result.items().get(0).dto().plotType()).isEqualTo("AREA");
        assertThat(result.items().get(0).dto().style()).containsEntry("fill", "#F2A93B");
    }

    @Test
    @DisplayName("坏条目收集为失败明细（保留原始下标），不影响其余条目")
    void parse_partial_failures() {
        String json = "["
                + "{\"plotType\":\"ICON\",\"geom\":{\"type\":\"Point\",\"coordinates\":[116.4,39.9]}},"
                + "{\"plotId\":\"not-a-uuid\",\"plotType\":\"ICON\","
                + "\"geom\":{\"type\":\"Point\",\"coordinates\":[116.4,39.9]}},"
                + "{\"plotId\":\"6f1c2a90-3b7d-4c55-9e21-000000000004\","
                + "\"geom\":{\"type\":\"Point\",\"coordinates\":[116.4,39.9]}}"
                + "]";
        var result = parser.parse(bytes(json), "bad.json");
        assertThat(result.items()).hasSize(1);
        assertThat(result.failures()).hasSize(2);
        assertThat(result.failures().get(0).index()).isEqualTo(1);
        assertThat(result.failures().get(0).reason()).contains("UUID");
        assertThat(result.failures().get(1).index()).isEqualTo(2);
        assertThat(result.failures().get(1).reason()).contains("plotType");
    }

    @Test
    @DisplayName("非 JSON 与不支持的顶层结构返回 6106")
    void parse_invalid_root() {
        assertThatThrownBy(() -> parser.parse(bytes("not json"), "x.json"))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_FILE_INVALID);
        assertThatThrownBy(() -> parser.parse(bytes("{\"foo\":1}"), "x.json"))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_FILE_INVALID);
        assertThatThrownBy(() -> parser.parse(new byte[0], "x.json"))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_FILE_INVALID);
    }

    private byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
