package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.log.EmgCompensationRecorder;
import com.ruoyi.emg.support.MutableClock;
import com.ruoyi.gis.spi.dto.AssetUploadCmd;
import com.ruoyi.gis.spi.dto.FeatureBatchCmd;
import com.ruoyi.gis.spi.dto.FeatureDto;
import com.ruoyi.gis.spi.dto.FeaturePage;
import com.ruoyi.gis.spi.dto.LayerPermissionQuery;
import com.ruoyi.gis.spi.dto.LayerRegisterCmd;
import com.ruoyi.gis.spi.dto.PrintRequest;
import com.ruoyi.gis.spi.dto.SpatialQuery;
import com.ruoyi.gis.spi.dto.TaskSubmitCmd;
import com.ruoyi.gis.spi.enums.GeometryType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * SPI 适配器降级测试（平台实现缺失场景）。
 *
 * <p>依据：详设 V1.0 §3.2 表 3-2 的「失败降级」列与 §3.10 降级容错。
 * 用「空 ObjectProvider」模拟业务独立部署（容器里没有平台 SPI 实现），
 * 逐条断言降级动作与待补偿登记——这是 B0 能脱离平台单跑的前提。</p>
 *
 * @author 项目实施组
 */
class EmgSpiAdapterDegradationTest {

    private final EmgCompensationRecorder recorder = new EmgCompensationRecorder();
    private final EmgSpiInvoker invoker =
            new EmgSpiInvoker(new EmgSpiCircuitBreaker(new MutableClock(Instant.parse("2026-01-13T10:00:00Z"))));

    /**
     * 空 SPI 提供者：模拟容器里没有平台实现。
     *
     * <p>用泛型方法而不是一个 {@code ObjectProvider<Object>} 字段：ObjectProvider 的泛型在
     * 构造注入上是不可变的，字段声明成 Object 再强转会触发 unchecked 警告且读起来别扭。</p>
     *
     * @param <S> SPI 接口类型
     * @return 永远取不到实现的提供者
     */
    @SuppressWarnings("unchecked")
    private <S> ObjectProvider<S> noSpi() {
        return mock(ObjectProvider.class);
    }

    @AfterEach
    void tearDown() {
        invoker.shutdown();
    }

    @Test
    @DisplayName("SPI-01 图层注册失败返回 null 并登记待补偿")
    void layer_degrades_to_null() {
        EmgLayerSpiAdapter adapter = new EmgLayerSpiAdapter(invoker, recorder, noSpi());
        LayerRegisterCmd cmd = new LayerRegisterCmd("emg_layer", "标绘成果", GeometryType.POINT, 4490,
                null, null, false, "emg");
        assertThat(adapter.registerLayer(cmd)).isNull();
        assertThat(adapter.updateStyle(null)).isFalse();
        assertThat(recorder.totalRecorded()).isGreaterThan(0);
        assertThat(recorder.pending()).extracting(EmgCompensationRecorder.Compensation::spiId)
                .contains("SPI-01");
    }

    @Test
    @DisplayName("SPI-02 物化失败抛 6032 并登记待补偿")
    void feature_throws_6032() {
        EmgFeatureSpiAdapter adapter = new EmgFeatureSpiAdapter(invoker, recorder, noSpi());
        FeatureBatchCmd cmd = new FeatureBatchCmd(1L, 4490, List.of(new FeatureDto(null, "POINT(1 2)", Map.of())));
        assertThatThrownBy(() -> adapter.batchSave(cmd))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLATFORM_UNAVAILABLE);
        assertThatThrownBy(() -> adapter.batchSave(new FeatureBatchCmd(1L, 4490,
                java.util.Collections.nCopies(1001, new FeatureDto(null, "POINT(1 2)", Map.of())))))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_BATCH_TOO_LARGE);
    }

    @Test
    @DisplayName("SPI-03 空间查询降级为空页，分页元信息回显入参")
    void spatial_returns_empty_page() {
        EmgSpatialQuerySpiAdapter adapter = new EmgSpatialQuerySpiAdapter(invoker, recorder, noSpi());
        SpatialQuery query = new SpatialQuery(List.of(1L), "POLYGON((0 0,1 0,1 1,0 0))", 4490,
                "INTERSECTS", null, 3, 50);
        FeaturePage page = adapter.byPolygon(query);
        assertThat(page.getTotal()).isZero();
        assertThat(page.getRows()).isEmpty();
        assertThat(page.getPageNum()).isEqualTo(3);
    }

    @Test
    @DisplayName("SPI-05 资产上传降级为 null（调用方本地暂存）")
    void asset_degrades() {
        EmgAssetSpiAdapter adapter = new EmgAssetSpiAdapter(invoker, recorder, noSpi());
        assertThat(adapter.upload(new AssetUploadCmd("a.svg", "image/svg+xml", new byte[]{1}, "emg-icon")))
                .isNull();
        assertThat(adapter.open(1L)).isNull();
        assertThat(adapter.url(1L)).isNull();
    }

    @Test
    @DisplayName("SPI-07 出图与 SPI-09 任务提交失败抛 6032")
    void print_and_task_throw() {
        EmgPrintSpiAdapter printAdapter = new EmgPrintSpiAdapter(invoker, recorder, noSpi());
        assertThatThrownBy(() -> printAdapter.render(new PrintRequest(null, "{\"zoom\":10}", "图", "PNG", Map.of())))
                .isInstanceOf(EmgBizException.class);
        EmgTaskSpiAdapter taskAdapter = new EmgTaskSpiAdapter(invoker, recorder, noSpi());
        assertThatThrownBy(() -> taskAdapter.submit(new TaskSubmitCmd("EXPORT", "k1", Map.of())))
                .isInstanceOf(EmgBizException.class);
        assertThat(taskAdapter.state(1L)).isNull();
    }

    @Test
    @DisplayName("SPI-10 权限判定降级为最小权限拒绝")
    void permission_denies_by_default() {
        EmgPermissionSpiAdapter adapter = new EmgPermissionSpiAdapter(invoker, recorder, noSpi());
        assertThat(adapter.canRead(1L, 2L)).isFalse();
        assertThat(adapter.canWrite(1L, 2L)).isFalse();
        assertThat(adapter.filterLayerIds(new LayerPermissionQuery(1L, null, List.of(2L)))).isEmpty();
    }

    @Test
    @DisplayName("SPI-12 字典降级为空集合，不抛异常")
    void dict_degrades_to_empty() {
        EmgDictSpiAdapter adapter = new EmgDictSpiAdapter(invoker, recorder, noSpi());
        assertThat(adapter.items("emg_event_type")).isEmpty();
        assertThat(adapter.items(null)).isEmpty();
    }

    @Test
    @DisplayName("SPI-08 审计失败只登记待补偿，不影响调用方")
    void audit_never_throws() {
        EmgAuditSpiAdapter adapter = new EmgAuditSpiAdapter(invoker, recorder, noSpi());
        adapter.record(new com.ruoyi.gis.spi.dto.AuditEvent(1L, "emg-room", "CREATE", "ROOM", "1",
                "detail", "trace", Map.of()));
        assertThat(recorder.totalRecorded()).isGreaterThan(0);
    }
}
