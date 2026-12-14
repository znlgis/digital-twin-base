package com.ruoyi.emg.security;

import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 口令错误次数守卫：连续失败达阈值后锁定一段时间。
 *
 * <p>依据：业务方案 §14.1 错误码 6005「口令错误次数超限：连续 5 次失败」与
 * 详设 §8.3「口令校验失败计数按用户与房间维度统计」；阈值与时长取
 * {@code emg.room.password-fail-limit}（默认 5）、{@code emg.room.password-lock-minutes}（默认 5）。</p>
 *
 * <h3>为什么计数维度是「房间 + 用户」</h3>
 * 只按房间计：一个人在房间里狂试会把所有人都锁住；只按用户计：一个人被锁后换个房间照样能试。
 * 组合维度同时满足「锁住尝试者」与「不牵连他人」。</p>
 *
 * <h3>为什么 B0 用本地内存而不是 Redis</h3>
 * 详设 §3.4 的 Redis 模型里没有口令失败计数这项 key；B0 阶段还没接入 Redis 客户端装配，
 * 单实例部署下本地计数即可满足验收。这里刻意把存储收敛成三方法（check/recordFailure/recordSuccess），
 * 多实例上线时只需换实现类，调用点不动。该取舍在交付说明中列为「待 P5 改造项」。</p>
 *
 * <p>本类线程安全：状态在 ConcurrentHashMap 中，单条记录的读写以「不可变小对象整体替换」完成。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgPasswordAttemptGuard {

    /** 失败阈值 */
    private final int failLimit;

    /** 锁定时长 */
    private final Duration lockDuration;

    /** 时钟，测试可注入固定时钟 */
    private final Clock clock;

    /** key = roomNo + "\u0000" + userId */
    private final Map<String, AttemptState> attempts = new ConcurrentHashMap<>();

    /**
     * Spring 装配用构造：使用系统 UTC 时钟。
     *
     * <p>不把 Clock 做成注入依赖：平台容器里没有 Clock bean，为此新增一个全局 bean
     * 会与平台配置产生隐性耦合（业务模块不装配时没人提供、装配时又要防重名）。
     * 测试需要固定时间时用下面的三参构造显式传入；这里只做时间比较，时区不影响判定结果。</p>
     *
     * @param failLimit   连续失败阈值，来自 {@code emg.room.password-fail-limit}，缺省 5
     * @param lockMinutes 锁定时长（分钟），来自 {@code emg.room.password-lock-minutes}，缺省 5
     * @throws IllegalArgumentException 阈值小于 1 或锁定时长小于 1 时抛出
     */
    @Autowired
    public EmgPasswordAttemptGuard(@Value("${emg.room.password-fail-limit:5}") int failLimit,
                                   @Value("${emg.room.password-lock-minutes:5}") int lockMinutes) {
        this(failLimit, lockMinutes, Clock.systemUTC());
    }

    /**
     * 测试与定制构造。
     *
     * @param failLimit   连续失败阈值
     * @param lockMinutes 锁定时长（分钟）
     * @param clock       时钟
     * @throws IllegalArgumentException 任一参数为空或越界时抛出
     */
    public EmgPasswordAttemptGuard(int failLimit, int lockMinutes, Clock clock) {
        if (failLimit < 1) {
            throw new IllegalArgumentException("emg.room.password-fail-limit 必须大于 0");
        }
        if (lockMinutes < 1) {
            throw new IllegalArgumentException("emg.room.password-lock-minutes 必须大于 0");
        }
        if (clock == null) {
            throw new IllegalArgumentException("clock 不能为空");
        }
        this.failLimit = failLimit;
        this.lockDuration = Duration.ofMinutes(lockMinutes);
        this.clock = clock;
    }

    /**
     * 校验前调用：处于锁定期则直接拒绝。
     *
     * @param roomNo 房间号
     * @param userId 用户 ID
     * @throws EmgBizException 处于锁定期抛 6005
     */
    public void checkNotLocked(String roomNo, Long userId) {
        AttemptState state = attempts.get(key(roomNo, userId));
        if (state == null || state.lockedUntil == null) {
            return;
        }
        if (clock.instant().isBefore(state.lockedUntil)) {
            long remainSeconds = Math.max(1, Duration.between(clock.instant(), state.lockedUntil).toSeconds());
            throw new EmgBizException(EmgErrorCode.ROOM_PASSWORD_LOCKED,
                    "口令连续错误次数过多，请 " + remainSeconds + " 秒后再试");
        }
        // 锁定已过期：清零，允许重新尝试
        attempts.remove(key(roomNo, userId));
    }

    /**
     * 记录一次口令错误；达到阈值时进入锁定期。
     *
     * @param roomNo 房间号
     * @param userId 用户 ID
     * @return 本次失败后剩余的尝试次数；0 表示已锁定
     */
    public int recordFailure(String roomNo, Long userId) {
        String key = key(roomNo, userId);
        AttemptState current = attempts.getOrDefault(key, AttemptState.empty());
        Instant now = clock.instant();
        int failures = current.failures + 1;
        if (failures >= failLimit) {
            attempts.put(key, new AttemptState(failures, now.plus(lockDuration)));
            return 0;
        }
        attempts.put(key, new AttemptState(failures, null));
        return failLimit - failures;
    }

    /**
     * 记录一次成功：清除计数。
     *
     * <p>成功后清零而不是减一：成功说明口令已被掌握，保留「差一次就锁」的状态
     * 只会让合法用户在下次手误时立刻被锁。</p>
     *
     * @param roomNo 房间号
     * @param userId 用户 ID
     */
    public void recordSuccess(String roomNo, Long userId) {
        attempts.remove(key(roomNo, userId));
    }

    /**
     * 当前失败次数（测试与运维排查用）。
     *
     * @param roomNo 房间号
     * @param userId 用户 ID
     * @return 连续失败次数
     */
    public int currentFailures(String roomNo, Long userId) {
        AttemptState state = attempts.get(key(roomNo, userId));
        return state == null ? 0 : state.failures;
    }

    /**
     * 组合 key，避免房间号与用户 ID 拼接歧义。
     *
     * @param roomNo 房间号
     * @param userId 用户 ID
     * @return 内部 key
     */
    private String key(String roomNo, Long userId) {
        return roomNo + '\u0000' + userId;
    }

    /**
     * 单条失败记录。
     *
     * @param failures    连续失败次数
     * @param lockedUntil 锁定截止时间，未锁定为 null
     */
    private record AttemptState(int failures, Instant lockedUntil) {

        /**
         * 空状态。
         *
         * @return 失败 0 次的初始状态
         */
        static AttemptState empty() {
            return new AttemptState(0, null);
        }
    }
}
