package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.support.MutableClock;
import com.ruoyi.gis.spi.exception.SpiErrorCode;
import com.ruoyi.gis.spi.exception.SpiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SPI 调用执行器测试。
 *
 * <p>依据：详设 V1.0 §3.2 表 3-2（超时、重试、退避）与 V1.2 §6.15.3（错误映射）。
 * 断言四条硬规则：只读可重试、写不重试、超时转 6032、契约错误码按语义翻译。</p>
 *
 * @author 项目实施组
 */
class EmgSpiInvokerTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-13T10:00:00Z"));
    private final EmgSpiInvoker invoker = new EmgSpiInvoker(new EmgSpiCircuitBreaker(clock));

    @AfterEach
    void tearDown() {
        invoker.shutdown();
    }

    @Test
    @DisplayName("只读调用失败后重试并成功")
    void read_only_retries() {
        AtomicInteger calls = new AtomicInteger();
        String result = invoker.invoke(EmgSpiCallPolicy.LAYER, true, () -> {
            if (calls.incrementAndGet() == 1) {
                throw new SpiException(SpiErrorCode.DATABASE_ERROR, "首次失败");
            }
            return "ok";
        });
        assertThat(result).isEqualTo("ok");
        assertThat(calls).hasValue(2);
    }

    @Test
    @DisplayName("写调用不重试：一次失败即抛出")
    void write_does_not_retry() {
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> invoker.invoke(EmgSpiCallPolicy.LAYER, false, () -> {
            calls.incrementAndGet();
            throw new SpiException(SpiErrorCode.DATABASE_ERROR, "写失败");
        })).isInstanceOf(EmgBizException.class);
        assertThat(calls).hasValue(1);
    }

    @Test
    @DisplayName("超时翻译为 6032，耗时受策略约束")
    void timeout_maps_to_6032() {
        long start = System.nanoTime();
        assertThatThrownBy(() -> invoker.invoke(EmgSpiCallPolicy.MAP_COMMAND, false, () -> {
            try {
                Thread.sleep(1_500L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "late";
        }))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLATFORM_UNAVAILABLE);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        assertThat(elapsedMs).as("SPI-11 超时 1 秒，不应等到 1.5 秒").isLessThan(1_450L);
    }

    @Test
    @DisplayName("契约错误码按语义翻译：坐标系无法识别 → 6101，数据库异常 → 6032")
    void translate_spi_error_codes() {
        assertThat(mapError(SpiErrorCode.CRS_UNRECOGNIZED)).isEqualTo(EmgErrorCode.TRANSPORT_PARAM_INVALID);
        assertThat(mapError(SpiErrorCode.DATABASE_ERROR)).isEqualTo(EmgErrorCode.PLATFORM_UNAVAILABLE);
        assertThat(mapError(SpiErrorCode.GEOMETRY_INVALID)).isEqualTo(EmgErrorCode.PLOT_GEOMETRY_INVALID);
        assertThat(mapError(SpiErrorCode.LAYER_NOT_FOUND)).isEqualTo(EmgErrorCode.DATA_NOT_VISIBLE);
        assertThat(mapError(SpiErrorCode.PERMISSION_DENIED)).isEqualTo(EmgErrorCode.PLOT_EDIT_DENIED);
        assertThat(mapError(SpiErrorCode.LAYER_CODE_DUPLICATED)).isEqualTo(EmgErrorCode.TRANSPORT_DUPLICATE);
        assertThat(mapError(SpiErrorCode.SPATIAL_PARSE_FAILED)).isEqualTo(EmgErrorCode.PLOT_GEOMETRY_INVALID);
        assertThat(mapError(SpiErrorCode.INTERNAL_ERROR)).isEqualTo(EmgErrorCode.PLATFORM_UNAVAILABLE);
    }

    @Test
    @DisplayName("参数非法不计入平台失败率，直接透传 6101")
    void illegal_argument_not_counted_as_platform_failure() {
        EmgSpiCircuitBreaker breaker = new EmgSpiCircuitBreaker(clock);
        EmgSpiInvoker localInvoker = new EmgSpiInvoker(breaker);
        try {
            assertThatThrownBy(() -> localInvoker.invoke(EmgSpiCallPolicy.DICT, true, () -> {
                throw new IllegalArgumentException("bad dict type");
            }))
                    .extracting(e -> ((EmgBizException) e).getErrorCode())
                    .isEqualTo(EmgErrorCode.TRANSPORT_PARAM_INVALID);
            for (int i = 0; i < 25; i++) {
                try {
                    localInvoker.invoke(EmgSpiCallPolicy.DICT, true, () -> {
                        throw new IllegalArgumentException("bad");
                    });
                } catch (EmgBizException ignored) {
                    // 预期异常
                }
            }
            assertThat(breaker.isOpen("SPI-12")).as("参数错误不应打开熔断").isFalse();
        } finally {
            localInvoker.shutdown();
        }
    }

    @Test
    @DisplayName("熔断打开时直接拒绝，不执行调用")
    void circuit_open_short_circuits() {
        EmgSpiCircuitBreaker breaker = new EmgSpiCircuitBreaker(clock);
        EmgSpiInvoker localInvoker = new EmgSpiInvoker(breaker);
        try {
            for (int i = 0; i < 20; i++) {
                breaker.failure("SPI-11");
            }
            AtomicInteger calls = new AtomicInteger();
            assertThatThrownBy(() -> localInvoker.invoke(EmgSpiCallPolicy.MAP_COMMAND, true, () -> {
                calls.incrementAndGet();
                return "x";
            })).isInstanceOf(EmgBizException.class);
            assertThat(calls).hasValue(0);
        } finally {
            localInvoker.shutdown();
        }
    }

    /**
     * 通过一次真实调用取得翻译结果。
     *
     * @param spiError 契约错误码
     * @return 翻译后的业务错误码
     */
    private EmgErrorCode mapError(SpiErrorCode spiError) {
        try {
            invoker.invoke(EmgSpiCallPolicy.AUDIT, false, () -> {
                throw new SpiException(spiError, "test");
            });
            return null;
        } catch (EmgBizException e) {
            return e.getErrorCode();
        }
    }
}
