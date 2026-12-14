package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.log.EmgCompensationRecorder;
import com.ruoyi.gis.spi.IPrintSpi;
import com.ruoyi.gis.spi.dto.AssetVO;
import com.ruoyi.gis.spi.dto.PrintRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * SPI-07 出图适配器：方案出图与汇报材料。
 *
 * <p>依据：表 3-2——超时 30 秒、不重试、失败「返回任务号，异步查询」。
 * B0 没有出图接口，但适配器先行落地：P4 方案域直接复用，避免那时再补一层超时与降级。
 * 失败时抛 6032——出图是用户显式发起的动作，必须给出明确失败提示，
 * 不能像视图快照那样静默降级。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgPrintSpiAdapter extends AbstractEmgSpiAdapter {

    private final ObjectProvider<IPrintSpi> printSpiProvider;

    /**
     * 构造适配器。
     *
     * @param invoker              SPI 执行器
     * @param compensationRecorder 待补偿登记器
     * @param printSpiProvider     平台出图契约实现，可缺失
     */
    public EmgPrintSpiAdapter(EmgSpiInvoker invoker, EmgCompensationRecorder compensationRecorder,
                              ObjectProvider<IPrintSpi> printSpiProvider) {
        super(invoker, compensationRecorder);
        this.printSpiProvider = printSpiProvider;
    }

    /**
     * 渲染出图。
     *
     * @param request 出图参数
     * @return 产物资产
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 平台不可用抛 6032
     */
    public AssetVO render(PrintRequest request) {
        IPrintSpi spi = spiOrNull(printSpiProvider);
        if (spi == null) {
            compensationRecorder.record(EmgSpiCallPolicy.PRINT.getSpiId(), "方案出图", "平台出图契约未装配");
            throw new com.ruoyi.emg.domain.exception.EmgBizException(
                    com.ruoyi.emg.domain.exception.EmgErrorCode.PLATFORM_UNAVAILABLE, "平台出图契约未装配");
        }
        return callOrThrow(EmgSpiCallPolicy.PRINT, false, "方案出图", () -> spi.render(request));
    }
}
