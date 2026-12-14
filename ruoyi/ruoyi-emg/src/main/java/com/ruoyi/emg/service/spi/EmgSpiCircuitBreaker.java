package com.ruoyi.emg.service.spi;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 按 SPI 维度的熔断器。
 *
 * <p>依据：详设 V1.0 §3.2 末段——「熔断按接口维度统计，当 30 秒窗口内失败率超过 50%
 * 且请求数不少于 20 次时打开熔断，持续 15 秒后放行一个探测请求，探测成功即恢复」。
 * 三个数字、两个条件、一个半开语义，全部硬编码进本类，调用方只问
 * {@link #allow(String)} 与上报结果。</p>
 *
 * <h3>为什么用滑动窗口而不是固定窗口</h3>
 * 固定窗口在窗口边界会出现「先 19 次失败、跨边界后再 1 次失败」被判为两次低样本，
 * 从而永远打不开熔断。滑动窗口按时间戳裁剪，判定与直觉一致。</p>
 *
 * <h3>为什么窗口只存布尔结果</h3>
 * 熔断只需要「请求数」与「失败数」，存全量请求对象会让每个 SPI 常驻 20—上百个对象，
 * 且没有额外价值。用环形数组（ArrayDeque + 时间戳裁剪）已足够。</p>
 *
 * <h3>半开状态怎么表达</h3>
 * 不用枚举状态机：{@code openUntil} 之前一律拒绝；到达 {@code openUntil} 后只放行
 * 一个探测请求（用 CAS 抢占探测位），探测成功则清空窗口并关闭，失败则重新打开 15 秒。
 * 这样状态只有「时间点 + 一个标志」，不容易写出非法中间态。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgSpiCircuitBreaker {

    /** 统计窗口长度 */
    private static final long WINDOW_MS = 30_000L;

    /** 打开熔断的最短持续时间 */
    private static final long OPEN_DURATION_MS = 15_000L;

    /** 打开熔断的最小样本数 */
    private static final int MIN_SAMPLES = 20;

    /** 失败率阈值（百分比） */
    private static final int FAILURE_RATE_PERCENT = 50;

    private final Clock clock;

    /** spiId -> 熔断状态 */
    private final Map<String, State> states = new ConcurrentHashMap<>();

    /**
     * Spring 装配用构造：系统 UTC 时钟。
     */
    public EmgSpiCircuitBreaker() {
        this(Clock.systemUTC());
    }

    /**
     * 测试用构造。
     *
     * @param clock 时钟
     */
    public EmgSpiCircuitBreaker(Clock clock) {
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    /**
     * 判断本次调用是否放行。
     *
     * @param spiId SPI 编号
     * @return 放行返回 true；熔断打开且冷却未到返回 false
     */
    public boolean allow(String spiId) {
        State state = states.computeIfAbsent(spiId, k -> new State());
        long now = clock.millis();
        synchronized (state) {
            if (state.openUntil == 0L) {
                return true;
            }
            if (now < state.openUntil) {
                return false;
            }
            // 冷却结束：只放行一个探测请求
            if (state.probeInFlight) {
                return false;
            }
            state.probeInFlight = true;
            return true;
        }
    }

    /**
     * 上报一次成功。
     *
     * @param spiId SPI 编号
     */
    public void success(String spiId) {
        State state = states.computeIfAbsent(spiId, k -> new State());
        long now = clock.millis();
        synchronized (state) {
            if (state.openUntil != 0L) {
                // 探测成功：关闭熔断并清空窗口
                state.openUntil = 0L;
                state.probeInFlight = false;
                state.samples.clear();
                return;
            }
            state.probeInFlight = false;
            prune(state, now);
            state.samples.addLast(new Sample(now, false));
            evaluate(state, now);
        }
    }

    /**
     * 上报一次失败。
     *
     * @param spiId SPI 编号
     */
    public void failure(String spiId) {
        State state = states.computeIfAbsent(spiId, k -> new State());
        long now = clock.millis();
        synchronized (state) {
            if (state.openUntil != 0L) {
                // 探测失败：重新打开
                state.openUntil = now + OPEN_DURATION_MS;
                state.probeInFlight = false;
                return;
            }
            prune(state, now);
            state.samples.addLast(new Sample(now, true));
            evaluate(state, now);
        }
    }

    /**
     * 按当前窗口判定是否打开熔断。
     *
     * <p>成功与失败后都要重新判定：失败率是「窗口内比例」，一次成功可能刚好把
     * 20 个样本凑齐而失败率仍高于阈值。若只在失败时判定，就会漏掉
     * 「11 失败 + 9 成功」这种「最后一条是成功但整体已不可用」的情况。</p>
     *
     * @param state 状态
     * @param now   当前毫秒
     */
    private void evaluate(State state, long now) {
        int total = state.samples.size();
        if (total < MIN_SAMPLES) {
            return;
        }
        long failures = state.samples.stream().filter(Sample::failed).count();
        if (failures * 100L / total > FAILURE_RATE_PERCENT) {
            state.openUntil = now + OPEN_DURATION_MS;
            state.probeInFlight = false;
        }
    }

    /**
     * 当前是否处于熔断打开状态（监控与测试用）。
     *
     * @param spiId SPI 编号
     * @return 打开返回 true
     */
    public boolean isOpen(String spiId) {
        State state = states.get(spiId);
        if (state == null) {
            return false;
        }
        synchronized (state) {
            return state.openUntil != 0L && clock.millis() < state.openUntil;
        }
    }

    /**
     * 窗口内样本数（测试与监控用）。
     *
     * @param spiId SPI 编号
     * @return 样本数
     */
    public int windowSize(String spiId) {
        State state = states.get(spiId);
        if (state == null) {
            return 0;
        }
        synchronized (state) {
            prune(state, clock.millis());
            return state.samples.size();
        }
    }

    /**
     * 清理超窗样本。
     *
     * @param state 状态
     * @param now   当前毫秒
     */
    private void prune(State state, long now) {
        while (!state.samples.isEmpty() && now - state.samples.peekFirst().timestamp() > WINDOW_MS) {
            state.samples.removeFirst();
        }
    }

    /**
     * 单个 SPI 的熔断状态。
     */
    private static final class State {

        /** 窗口内样本，时间升序 */
        private final Deque<Sample> samples = new ArrayDeque<>();

        /** 熔断打开截止时间，0 表示关闭 */
        private long openUntil;

        /** 是否有探测请求在飞行中 */
        private boolean probeInFlight;
    }

    /**
     * 一个样本：时间戳 + 是否失败。
     *
     * @param timestamp 毫秒
     * @param failed    是否失败
     */
    private record Sample(long timestamp, boolean failed) {
    }
}
