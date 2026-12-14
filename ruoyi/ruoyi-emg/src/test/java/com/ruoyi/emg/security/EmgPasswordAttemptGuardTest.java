package com.ruoyi.emg.security;

import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.support.MutableClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 口令失败守卫测试。
 *
 * <p>依据：业务方案 §14.1 错误码 6005「连续 5 次失败」与详设 §8.3。
 * 断言：计数到阈值锁定、锁定期内拒绝、到期解锁、成功清零、按房间+用户隔离。</p>
 *
 * @author 项目实施组
 */
class EmgPasswordAttemptGuardTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-13T10:00:00Z"));
    private final EmgPasswordAttemptGuard guard = new EmgPasswordAttemptGuard(5, 5, clock);

    @Test
    @DisplayName("连续 5 次失败后锁定，第 5 次返回 0 剩余次数")
    void lock_after_five_failures() {
        for (int i = 0; i < 4; i++) {
            assertThat(guard.recordFailure("FIRE202601130001", 10086L)).isEqualTo(4 - i);
        }
        assertThat(guard.recordFailure("FIRE202601130001", 10086L)).isZero();
        assertThatThrownBy(() -> guard.checkNotLocked("FIRE202601130001", 10086L))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.ROOM_PASSWORD_LOCKED);
    }

    @Test
    @DisplayName("锁定 5 分钟后自动解锁")
    void unlock_after_lock_window() {
        for (int i = 0; i < 5; i++) {
            guard.recordFailure("FIRE202601130001", 10086L);
        }
        assertThatThrownBy(() -> guard.checkNotLocked("FIRE202601130001", 10086L))
                .isInstanceOf(EmgBizException.class);

        clock.advance(Duration.ofMinutes(5).plusSeconds(1));
        assertThatCode(() -> guard.checkNotLocked("FIRE202601130001", 10086L))
                .doesNotThrowAnyException();
        assertThat(guard.currentFailures("FIRE202601130001", 10086L)).isZero();
    }

    @Test
    @DisplayName("成功一次即清零计数")
    void success_resets_counter() {
        guard.recordFailure("FIRE202601130001", 10086L);
        guard.recordFailure("FIRE202601130001", 10086L);
        guard.recordSuccess("FIRE202601130001", 10086L);
        assertThat(guard.currentFailures("FIRE202601130001", 10086L)).isZero();
        assertThat(guard.recordFailure("FIRE202601130001", 10086L)).isEqualTo(4);
    }

    @Test
    @DisplayName("计数按房间+用户隔离：他人被锁不影响我")
    void isolated_by_room_and_user() {
        for (int i = 0; i < 5; i++) {
            guard.recordFailure("FIRE202601130001", 10086L);
        }
        assertThatCode(() -> guard.checkNotLocked("FIRE202601130001", 10087L))
                .doesNotThrowAnyException();
        assertThatCode(() -> guard.checkNotLocked("FIRE202601130002", 10086L))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("非法配置拒绝构造")
    void reject_invalid_config() {
        assertThatThrownBy(() -> new EmgPasswordAttemptGuard(0, 5, clock))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new EmgPasswordAttemptGuard(5, 0, clock))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
