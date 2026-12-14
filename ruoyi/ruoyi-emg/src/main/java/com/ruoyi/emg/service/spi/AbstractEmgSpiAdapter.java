package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.log.EmgCompensationRecorder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.function.Function;

/**
 * SPI 适配器基类：统一「平台实现缺失」与「调用失败后降级」两条路径。
 *
 * <p>依据：详设 V1.0 §3.2 表 3-2。12 个适配器共享同样的骨架：</p>
 * <ol>
 *   <li>平台 SPI 实现不在容器里（业务独立部署或纯业务单跑）→ 直接走降级；</li>
 *   <li>调用失败 → 登记待补偿并按表 3-2 的降级动作返回兜底值（或按约定抛出）。</li>
 * </ol>
 *
 * <h3>为什么用 ObjectProvider 而不是直接注入</h3>
 * 业务模块允许在没有平台实现的场景下启动（独立部署时 SPI 由 HTTP 适配器替换，
 * B0 尚未提供）。直接注入会在启动期报「找不到 bean」，把一个可降级的依赖变成硬依赖，
 * 违背 §3.10 的降级原则。</p>
 *
 * <h3>为什么降级动作放在适配器而不是基类</h3>
 * 每个 SPI 的降级语义不同（返回空集、返回 null、抛 6032、落本地队列）。
 * 基类只提供「捕获 + 登记 + 兜底」的模板，语义判断留在各自适配器里，
 * 免得出现「基类默认返回 null，所有调用点都被迫判空」的糟糕默认。</p>
 *
 * @author 项目实施组
 */
public abstract class AbstractEmgSpiAdapter {

    /** 子类日志 */
    protected final Logger log = LoggerFactory.getLogger(getClass());

    /** SPI 调用执行器 */
    protected final EmgSpiInvoker invoker;

    /** 待补偿登记器 */
    protected final EmgCompensationRecorder compensationRecorder;

    /**
     * 构造适配器基类。
     *
     * @param invoker              SPI 调用执行器
     * @param compensationRecorder 待补偿登记器
     */
    protected AbstractEmgSpiAdapter(EmgSpiInvoker invoker, EmgCompensationRecorder compensationRecorder) {
        this.invoker = invoker;
        this.compensationRecorder = compensationRecorder;
    }

    /**
     * 取平台 SPI 实现，缺失返回 null。
     *
     * @param provider 可选提供者
     * @param <S>      SPI 接口类型
     * @return 实现或 null
     */
    protected <S> S spiOrNull(ObjectProvider<S> provider) {
        return provider == null ? null : provider.getIfAvailable();
    }

    /**
     * 执行调用并在失败时降级。
     *
     * @param policy   调用策略
     * @param readOnly 是否只读方法
     * @param scenario 业务场景描述（写入待补偿记录）
     * @param action   实际调用
     * @param fallback 失败时返回的兜底值提供者；可为 null 表示返回 null
     * @param <T>      返回类型
     * @return 调用结果或兜底值
     */
    protected <T> T callOrFallback(EmgSpiCallPolicy policy, boolean readOnly, String scenario,
                                   java.util.function.Supplier<T> action,
                                   java.util.function.Supplier<T> fallback) {
        try {
            return invoker.invoke(policy, readOnly, action);
        } catch (EmgBizException e) {
            compensationRecorder.record(policy.getSpiId(), scenario, e.resolveMessage());
            return fallback == null ? null : fallback.get();
        }
    }

    /**
     * 执行调用并在失败时抛出业务异常（调用方明确要求「失败即阻断」的场景）。
     *
     * @param policy   调用策略
     * @param readOnly 是否只读方法
     * @param scenario 业务场景描述
     * @param action   实际调用
     * @param <T>      返回类型
     * @return 调用结果
     * @throws EmgBizException 失败时抛出（已翻译成业务码）
     */
    protected <T> T callOrThrow(EmgSpiCallPolicy policy, boolean readOnly, String scenario,
                                java.util.function.Supplier<T> action) {
        try {
            return invoker.invoke(policy, readOnly, action);
        } catch (EmgBizException e) {
            compensationRecorder.record(policy.getSpiId(), scenario, e.resolveMessage());
            throw e;
        }
    }

    /**
     * 空列表兜底。
     *
     * @param <T> 元素类型
     * @return 空不可变列表
     */
    protected static <T> List<T> emptyList() {
        return List.of();
    }

    /**
     * 应用平台实现到调用参数（便捷方法，减少适配器里的 lambda 噪音）。
     *
     * @param spi    平台实现，非空
     * @param action 调用逻辑
     * @param <S>    SPI 类型
     * @param <T>    返回类型
     * @return 调用结果提供者
     */
    protected static <S, T> java.util.function.Supplier<T> apply(S spi, Function<S, T> action) {
        return () -> action.apply(spi);
    }
}
