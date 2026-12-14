package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.support.MutableClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SPI 熔断器测试。
 *
 * <p>依据：详设 V1.0 §3.2 末段——30 秒窗口内失败率超过 50% 且请求数不少于 20 次时打开，
 * 持续 15 秒后放行一个探测请求，探测成功即恢复。这里用可变时钟精确推进，
 * 覆盖「样本不足不打开」「失败率不过半不打开」「冷却后只放一个探测」三个边界。</p>
 *
 * @author 项目实施组
 */
class EmgSpiCircuitBreakerTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-13T10:00:00Z"));
    private final EmgSpiCircuitBreaker breaker = new EmgSpiCircuitBreaker(clock);

    @Test
    @DisplayName("样本不足 20 次时即使全部失败也不打开")
    void not_open_below_min_samples() {
        for (int i = 0; i < 19; i++) {
            breaker.failure("SPI-01");
        }
        assertThat(breaker.isOpen("SPI-01")).isFalse();
        assertThat(breaker.allow("SPI-01")).isTrue();
    }

    @Test
    @DisplayName("20 次中失败 11 次（55%）打开熔断")
    void open_when_failure_rate_exceeds_half() {
        for (int i = 0; i < 20; i++) {
            if (i < 11) {
                breaker.failure("SPI-01");
            } else {
                breaker.success("SPI-01");
            }
        }
        assertThat(breaker.isOpen("SPI-01")).isTrue();
        assertThat(breaker.allow("SPI-01")).isFalse();
    }

    @Test
    @DisplayName("恰好 50% 失败不打开（条件是「超过 50%」）")
    void half_failure_rate_stays_closed() {
        for (int i = 0; i < 20; i++) {
            if (i < 10) {
                breaker.failure("SPI-02");
            } else {
                breaker.success("SPI-02");
            }
        }
        assertThat(breaker.isOpen("SPI-02")).isFalse();
    }

    @Test
    @DisplayName("15 秒后只放行一个探测，探测失败重新打开")
    void half_open_probe_failure_reopens() {
        for (int i = 0; i < 20; i++) {
            breaker.failure("SPI-03");
        }
        assertThat(breaker.allow("SPI-03")).isFalse();
        clock.advance(Duration.ofSeconds(15).plusMillis(1));
        assertThat(breaker.allow("SPI-03")).as("冷却后放行探测").isTrue();
        assertThat(breaker.allow("SPI-03")).as("同一时刻只放行一个探测").isFalse();
        breaker.failure("SPI-03");
        assertThat(breaker.isOpen("SPI-03")).isTrue();
    }

    @Test
    @DisplayName("探测成功后关闭熔断并清空窗口")
    void half_open_probe_success_closes() {
        for (int i = 0; i < 20; i++) {
            breaker.failure("SPI-04");
        }
        clock.advance(Duration.ofSeconds(16));
        assertThat(breaker.allow("SPI-04")).isTrue();
        breaker.success("SPI-04");
        assertThat(breaker.isOpen("SPI-04")).isFalse();
        assertThat(breaker.allow("SPI-04")).isTrue();
        assertThat(breaker.windowSize("SPI-04")).isZero();
    }

    @Test
    @DisplayName("窗口外样本被裁剪，不会长期累积触发熔断")
    void window_prunes_old_samples() {
        // 20 次中失败 5 次（25%）：凑满样本但不打开
        for (int i = 0; i < 20; i++) {
            if (i < 5) {
                breaker.failure("SPI-05");
            } else {
                breaker.success("SPI-05");
            }
        }
        assertThat(breaker.windowSize("SPI-05")).isEqualTo(20);
        clock.advance(Duration.ofSeconds(31));
        // 窗口内旧样本已过期；再补 19 次失败仍不足 20 次
        for (int i = 0; i < 19; i++) {
            breaker.failure("SPI-05");
        }
        assertThat(breaker.windowSize("SPI-05")).isEqualTo(19);
    }
}
