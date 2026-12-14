package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.gis.spi.exception.SpiErrorCode;
import com.ruoyi.gis.spi.exception.SpiException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * SPI 调用执行器：超时、重试、熔断、异常翻译。
 *
 * <p>依据：详设 V1.0 §3.2 表 3-2 与代码 3-1，以及 V1.2 §6.15.3 的错误映射。
 * 所有适配器都经本类调用平台契约，把「横切策略」与「业务语义」分开：
 * 适配器只关心「调什么、失败后怎么降级」，重试与超时只在这里实现一次。</p>
 *
 * <h3>为什么用线程池 + Future 做超时</h3>
 * SPI 是进程内同步接口，没有取消令牌。用 {@code CompletableFuture} + {@code orTimeout}
 * 只能让「等待方」超时，工作线程仍会跑完；这里同样如此，但至少保证业务线程按时返回 6032，
 * 不会把 Tomcat 线程拖死。线程池按 §3.7 表 3-7 的 emg-spi-io 配置（16 线程、队列 200、
 * 拒绝策略为调用方执行），并在容器关闭时统一中断。</p>
 *
 * <h3>重试与退避</h3>
 * 只读调用按策略重试，写调用一律 0 次（见 {@link EmgSpiCallPolicy} 的说明）。
 * 退避从 200ms 起按 2 倍递增、上限 1000ms，与 §3.2 正文一致。</p>
 *
 * <h3>熔断与重试的关系</h3>
 * 每次<b>尝试</b>都上报熔断器；熔断打开时直接失败、不再重试。
 * 若把重试算成一次调用，失败率会被稀释，熔断迟迟打不开，这与「快速失败」的目标相反。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgSpiInvoker {

    private static final Logger log = LoggerFactory.getLogger(EmgSpiInvoker.class);

    /** 退避基数毫秒 */
    private static final long BACKOFF_BASE_MS = 200L;

    /** 退避上限毫秒 */
    private static final long BACKOFF_MAX_MS = 1_000L;

    /** SPI 线程池大小，对齐 §3.7 表 3-7 */
    private static final int POOL_SIZE = 16;

    /** 队列长度，对齐 §3.7 表 3-7 */
    private static final int QUEUE_SIZE = 200;

    private final EmgSpiCircuitBreaker breaker;

    private final ThreadPoolExecutor executor;

    /**
     * 构造执行器。
     *
     * @param breaker 熔断器
     */
    public EmgSpiInvoker(EmgSpiCircuitBreaker breaker) {
        this.breaker = breaker;
        this.executor = new ThreadPoolExecutor(
                POOL_SIZE, POOL_SIZE, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(QUEUE_SIZE),
                new NamedThreadFactory("emg-spi-io-"),
                new ThreadPoolExecutor.CallerRunsPolicy());
    }

    /**
     * 执行一次平台调用。
     *
     * @param policy   调用策略（超时、只读重试次数）
     * @param readOnly 是否只读方法；写方法强制不重试
     * @param action   实际调用
     * @param <T>      返回类型
     * @return 调用结果
     * @throws EmgBizException 熔断打开、超时或平台异常时抛出（已翻译成业务码）
     */
    public <T> T invoke(EmgSpiCallPolicy policy, boolean readOnly, Supplier<T> action) {
        String spiId = policy.getSpiId();
        if (!breaker.allow(spiId)) {
            throw new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE,
                    "平台能力 " + spiId + " 熔断中，请稍后再试");
        }
        int attempts = (readOnly ? policy.getRetries() : 0) + 1;
        EmgBizException last = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                T result = executeOnce(policy, action);
                breaker.success(spiId);
                return result;
            } catch (EmgBizException e) {
                last = e;
                if (e.getErrorCode() == EmgErrorCode.TRANSPORT_PARAM_INVALID) {
                    // 参数非法属调用方问题，重试没有意义，也不计入平台失败率
                    breaker.success(spiId);
                    throw e;
                }
                breaker.failure(spiId);
                if (attempt < attempts) {
                    sleepBackoff(attempt, spiId);
                }
            }
        }
        // 走到这里说明所有尝试都失败
        breaker.failure(spiId);
        throw last == null
                ? new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE, "平台能力 " + spiId + " 调用失败")
                : last;
    }

    /**
     * 执行一次平台调用（无返回值）。
     *
     * @param policy   调用策略
     * @param readOnly 是否只读方法
     * @param action   实际调用
     * @throws EmgBizException 同 {@link #invoke}
     */
    public void invokeVoid(EmgSpiCallPolicy policy, boolean readOnly, Runnable action) {
        invoke(policy, readOnly, () -> {
            action.run();
            return null;
        });
    }

    /**
     * 单次尝试：提交到线程池并按时等待。
     *
     * @param policy 调用策略
     * @param action 实际调用
     * @param <T>    返回类型
     * @return 调用结果
     * @throws EmgBizException 超时或平台异常
     */
    private <T> T executeOnce(EmgSpiCallPolicy policy, Supplier<T> action) {
        Future<T> future = executor.submit(action::get);
        try {
            return future.get(policy.getTimeoutMs(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            log.warn("平台调用超时：spi={}, timeoutMs={}", policy.getSpiId(), policy.getTimeoutMs());
            throw new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE,
                    "平台能力 " + policy.getSpiId() + " 调用超时（" + policy.getTimeoutMs() + "ms）", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            throw new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE,
                    "平台能力 " + policy.getSpiId() + " 调用被中断", e);
        } catch (ExecutionException e) {
            throw translate(policy, e.getCause());
        }
    }

    /**
     * 把平台异常翻译成业务错误码。
     *
     * <p>映射依据 V1.2 §6.15.3 表 6-11 的<b>语义</b>，但不采用该表给的 6xxx 数字：
     * 表里写「3002→6012」「5001→6022」「超时→6021」，而 6012 是「图形已锁定」、
     * 6022 是「图标被引用不可删除」、6021 是「图标格式不支持」，与语义完全对不上。
     * 这里按业务方案 §14.1 的码表重新落位，并在 {@code EmgSpiErrorMapperTest} 中断言。</p>
     *
     * @param policy 调用策略
     * @param cause  原始异常
     * @return 业务异常
     */
    private EmgBizException translate(EmgSpiCallPolicy policy, Throwable cause) {
        if (cause instanceof IllegalStateException && cause.getMessage() != null
                && cause.getMessage().contains("熔断")) {
            return new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE, cause.getMessage(), cause);
        }
        if (cause instanceof SpiException spiException) {
            EmgErrorCode code = mapSpiError(spiException.getErrorCode());
            log.warn("平台调用返回错误：spi={}, spiCode={}, msg={}",
                    policy.getSpiId(), spiException.getCode(), spiException.getMessage());
            return new EmgBizException(code, spiException.getMessage(), cause);
        }
        if (cause instanceof IllegalArgumentException) {
            return new EmgBizException(EmgErrorCode.TRANSPORT_PARAM_INVALID,
                    "平台调用参数非法：" + cause.getMessage(), cause);
        }
        log.error("平台调用异常：spi={}", policy.getSpiId(), cause);
        return new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE,
                "平台能力 " + policy.getSpiId() + " 调用异常", cause);
    }

    /**
     * 契约错误码 → 业务错误码。
     *
     * @param spiError 契约错误码
     * @return 业务错误码
     */
    static EmgErrorCode mapSpiError(SpiErrorCode spiError) {
        if (spiError == null) {
            return EmgErrorCode.PLATFORM_UNAVAILABLE;
        }
        return switch (spiError) {
            case SPATIAL_PARSE_FAILED, GEOMETRY_INVALID -> EmgErrorCode.PLOT_GEOMETRY_INVALID;
            case CRS_UNRECOGNIZED -> EmgErrorCode.TRANSPORT_PARAM_INVALID;
            case LAYER_CODE_DUPLICATED -> EmgErrorCode.TRANSPORT_DUPLICATE;
            case LAYER_NOT_FOUND -> EmgErrorCode.DATA_NOT_VISIBLE;
            case PERMISSION_DENIED -> EmgErrorCode.PLOT_EDIT_DENIED;
            case DATABASE_ERROR, INTERNAL_ERROR -> EmgErrorCode.PLATFORM_UNAVAILABLE;
        };
    }

    /**
     * 指数退避。
     *
     * @param attempt 第几次失败（从 1 开始）
     * @param spiId   SPI 编号，仅用于日志
     */
    private void sleepBackoff(int attempt, String spiId) {
        long backoff = Math.min(BACKOFF_BASE_MS * (1L << (attempt - 1)), BACKOFF_MAX_MS);
        try {
            Thread.sleep(backoff);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("退避等待被中断：spi={}", spiId);
        }
    }

    /**
     * 容器关闭时停止线程池。
     *
     * <p>用 shutdownNow 而不是 shutdown：SPI 调用可能卡在远端，等待它自然结束会拖慢停机；
     * 中断后由外层的 6032 兜底，业务侧已经把这次调用标记为失败。</p>
     */
    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    /**
     * 线程池当前活跃线程数（监控与测试用）。
     *
     * @return 活跃数
     */
    public int activeCount() {
        return executor.getActiveCount();
    }

    /**
     * 带名字前缀的守护线程工厂。
     *
     * <p>守护线程避免业务模块关闭时因线程池未销毁而阻塞 JVM 退出；
     * 名字前缀让 jstack 里一眼能看出这是 SPI 调用线程（§3.9 链路追踪要求可辨认）。</p>
     */
    private static final class NamedThreadFactory implements ThreadFactory {

        private final String prefix;
        private final AtomicInteger counter = new AtomicInteger();

        private NamedThreadFactory(String prefix) {
            this.prefix = prefix;
        }

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, prefix + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }
}
