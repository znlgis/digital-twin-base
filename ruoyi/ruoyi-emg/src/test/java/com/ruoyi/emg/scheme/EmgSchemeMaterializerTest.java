package com.ruoyi.emg.scheme;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.domain.entity.EmgScheme;
import com.ruoyi.emg.domain.entity.EmgSchemeVersion;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.mapper.EmgSchemeMapper;
import com.ruoyi.emg.service.spi.EmgFeatureSpiAdapter;
import com.ruoyi.emg.service.spi.EmgLayerSpiAdapter;
import com.ruoyi.gis.spi.dto.FeatureBatchCmd;
import com.ruoyi.gis.spi.dto.FeatureSaveResult;
import com.ruoyi.gis.spi.dto.LayerRegisterCmd;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 物化器测试（E711）。
 *
 * <p>覆盖任务书要求的「物化失败 6032 + 可重试标记」：断言失败时
 * {@code materialize_status=FAILED} 与失败原因被落库、图层 ID 被保留（重试复用），
 * 并且要素写入部分失败同样返回 6032。</p>
 *
 * @author 项目实施组
 */
class EmgSchemeMaterializerTest {

    private static final Long SCHEME_ID = 81L;

    private final EmgLayerSpiAdapter layerSpiAdapter = mock(EmgLayerSpiAdapter.class);
    private final EmgFeatureSpiAdapter featureSpiAdapter = mock(EmgFeatureSpiAdapter.class);
    private final EmgSchemeMapper schemeMapper = mock(EmgSchemeMapper.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final EmgGeoJsonWktConverter wktConverter = new EmgGeoJsonWktConverter(objectMapper);
    private final EmgSchemeMaterializer materializer = new EmgSchemeMaterializer(layerSpiAdapter,
            featureSpiAdapter, wktConverter, schemeMapper, objectMapper);

    @Test
    @DisplayName("E711：图层注册失败返回 6032，并落 FAILED 可重试标记")
    void register_failure_marks_retryable() {
        when(layerSpiAdapter.registerLayer(any(LayerRegisterCmd.class))).thenReturn(null);
        assertThatThrownBy(() -> materializer.materialize(scheme(), version("Point"), "成果图层", null))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.PLATFORM_UNAVAILABLE.getCode());
        verify(schemeMapper).updateMaterialize(eq(SCHEME_ID), eq("FAILED"), isNull(), anyString(), any());
    }

    @Test
    @DisplayName("E711：要素写入部分失败返回 6032，保留已注册的图层 ID 供重试复用")
    void feature_partial_failure_keeps_layer_for_retry() {
        when(layerSpiAdapter.registerLayer(any(LayerRegisterCmd.class))).thenReturn(501L);
        when(featureSpiAdapter.batchSave(any(FeatureBatchCmd.class)))
                .thenReturn(new FeatureSaveResult(0, 1, List.of("p1"), List.of("几何非法")));

        assertThatThrownBy(() -> materializer.materialize(scheme(), version("Point"), null, null))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.PLATFORM_UNAVAILABLE.getCode());

        ArgumentCaptor<String> statusCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Long> layerCaptor = ArgumentCaptor.forClass(Long.class);
        ArgumentCaptor<String> noteCaptor = ArgumentCaptor.forClass(String.class);
        verify(schemeMapper, org.mockito.Mockito.atLeast(2)).updateMaterialize(eq(SCHEME_ID),
                statusCaptor.capture(), layerCaptor.capture(), noteCaptor.capture(), any());
        // 至少有一次把状态写成 FAILED 且带上图层 501（重试时复用，避免重复建层）
        assertThat(statusCaptor.getAllValues()).contains("FAILED");
        assertThat(layerCaptor.getAllValues()).contains(501L);
    }

    @Test
    @DisplayName("E711：物化成功时写入 SUCCESS 与要素数")
    void success_writes_status_and_count() {
        when(layerSpiAdapter.registerLayer(any(LayerRegisterCmd.class))).thenReturn(502L);
        when(featureSpiAdapter.batchSave(any(FeatureBatchCmd.class)))
                .thenReturn(new FeatureSaveResult(1, 0, List.of(), List.of()));

        EmgSchemeMaterializer.Result result = materializer.materialize(scheme(), version("Point"),
                "成果图层", null);
        assertThat(result.layerId()).isEqualTo(502L);
        assertThat(result.featureCount()).isEqualTo(1);
        verify(schemeMapper).updateMaterialize(eq(SCHEME_ID), eq("SUCCESS"), eq(502L), isNull(), any());

        ArgumentCaptor<FeatureBatchCmd> captor = ArgumentCaptor.forClass(FeatureBatchCmd.class);
        verify(featureSpiAdapter).batchSave(captor.capture());
        assertThat(captor.getValue().getSrid()).isEqualTo(4490);
        assertThat(captor.getValue().getFeatures()).hasSize(1);
        assertThat(captor.getValue().getFeatures().get(0).getWkt()).isEqualTo("POINT(120.1 30.2)");
    }

    @Test
    @DisplayName("E711：重试时复用已记录的图层 ID，不再调用 SPI-01")
    void retry_reuses_layer_id() {
        EmgScheme scheme = scheme();
        scheme.setMaterializeLayerId(503L);
        when(featureSpiAdapter.batchSave(any(FeatureBatchCmd.class)))
                .thenReturn(new FeatureSaveResult(1, 0, List.of(), List.of()));
        EmgSchemeMaterializer.Result result = materializer.materialize(scheme, version("Point"), null, null);
        assertThat(result.layerId()).isEqualTo(503L);
        verify(layerSpiAdapter, org.mockito.Mockito.never()).registerLayer(any());
    }

    @Test
    @DisplayName("E711：快照缺失返回 6114")
    void missing_snapshot_returns_6114() {
        EmgSchemeVersion version = version("Point");
        version.setSnapshotData(null);
        assertThatThrownBy(() -> materializer.materialize(scheme(), version, null, null))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.DATA_NOT_VISIBLE.getCode());
    }

    /**
     * 方案。
     *
     * @return 方案
     */
    private EmgScheme scheme() {
        EmgScheme scheme = new EmgScheme();
        scheme.setSchemeId(SCHEME_ID);
        scheme.setSchemeNo("SCFIRE202601130001");
        scheme.setSchemeName("火灾复盘");
        return scheme;
    }

    /**
     * 版本（含一个点图形）。
     *
     * @param geoType 几何类型文本（仅用于注释说明）
     * @return 版本
     */
    private EmgSchemeVersion version(String geoType) {
        EmgSchemeVersion version = new EmgSchemeVersion();
        version.setVersionId(101L);
        version.setSchemeId(SCHEME_ID);
        version.setVersionNo(1);
        version.setSnapshotData("{\"plots\":[{\"plotId\":\"p1\",\"plotType\":\"ICON\","
                + "\"geom\":{\"type\":\"Point\",\"coordinates\":[120.1,30.2]},\"zindex\":100}]}");
        return version;
    }
}
