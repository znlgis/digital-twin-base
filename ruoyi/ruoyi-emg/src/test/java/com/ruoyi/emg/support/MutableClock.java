package com.ruoyi.emg.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

/**
 * 可推进的测试时钟。
 *
 * <p>熔断与口令锁定都依赖「时间流逝」，用真实 sleep 会让测试慢且不稳定
 * （CI 上偶发的 20ms 抖动就可能让「15 秒后放行」变成随机通过/失败）。
 * 用可变时钟把时间前移，断言的是逻辑而不是调度精度。</p>
 *
 * @author 项目实施组
 */
public final class MutableClock extends Clock {

    private Instant instant;
    private final ZoneId zone;

    /**
     * 以指定时刻构造。
     *
     * @param instant 初始时刻
     */
    public MutableClock(Instant instant) {
        this(instant, ZoneId.of("UTC"));
    }

    /**
     * 以指定时刻与时区构造。
     *
     * @param instant 初始时刻
     * @param zone    时区
     */
    public MutableClock(Instant instant, ZoneId zone) {
        this.instant = instant;
        this.zone = zone;
    }

    /**
     * 前移时间。
     *
     * @param duration 前移量
     */
    public void advance(Duration duration) {
        this.instant = this.instant.plus(duration);
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId newZone) {
        return new MutableClock(instant, newZone);
    }

    @Override
    public Instant instant() {
        return instant;
    }
}
