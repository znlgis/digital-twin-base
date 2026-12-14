package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.log.EmgCompensationRecorder;
import com.ruoyi.gis.spi.IAuditSpi;
import com.ruoyi.gis.spi.dto.AuditEvent;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * SPI-08 审计适配器。
 *
 * <p>依据：表 3-2——超时 2 秒、重试 2 次、失败「落本地审计队列，异步重投」。
 * 审计是旁路能力：写审计失败绝不能影响主业务（发布、共享、导出都挂着它），
 * 因此本适配器永不抛异常，失败只登记到 {@link EmgCompensationRecorder}。</p>
 *
 * <p>重试 2 次是表 3-2 里给只读接口之外仅有的例外：审计记录是幂等追加
 * （同一事件重复入库只多一条重复留痕，不会破坏业务状态），因此可以重试。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgAuditSpiAdapter extends AbstractEmgSpiAdapter {

    private final ObjectProvider<IAuditSpi> auditSpiProvider;

    /**
     * 构造适配器。
     *
     * @param invoker              SPI 执行器
     * @param compensationRecorder 待补偿登记器
     * @param auditSpiProvider     平台审计契约实现，可缺失
     */
    public EmgAuditSpiAdapter(EmgSpiInvoker invoker, EmgCompensationRecorder compensationRecorder,
                              ObjectProvider<IAuditSpi> auditSpiProvider) {
        super(invoker, compensationRecorder);
        this.auditSpiProvider = auditSpiProvider;
    }

    /**
     * 写一条审计事件。
     *
     * @param event 审计事件
     */
    public void record(AuditEvent event) {
        IAuditSpi spi = spiOrNull(auditSpiProvider);
        if (spi == null) {
            compensationRecorder.record(EmgSpiCallPolicy.AUDIT.getSpiId(), "平台审计留痕", "平台审计契约未装配");
            return;
        }
        // 审计允许重试：追加语义幂等（重复只会多一条留痕，不影响业务状态）
        callOrFallback(EmgSpiCallPolicy.AUDIT, true, "平台审计留痕", () -> {
            spi.record(event);
            return Boolean.TRUE;
        }, () -> Boolean.FALSE);
    }
}
