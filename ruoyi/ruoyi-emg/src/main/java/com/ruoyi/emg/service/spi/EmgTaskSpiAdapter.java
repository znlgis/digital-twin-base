package com.ruoyi.emg.service.spi;

import com.ruoyi.emg.log.EmgCompensationRecorder;
import com.ruoyi.gis.spi.ITaskSpi;
import com.ruoyi.gis.spi.dto.TaskStateVO;
import com.ruoyi.gis.spi.dto.TaskSubmitCmd;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * SPI-09 异步任务适配器：导出与批量发布。
 *
 * <p>依据：表 3-2——超时 5 秒、失败「返回 6032 并提示稍后重试」。
 * 提交失败必须抛出：任务号是后续轮询的唯一凭据，静默返回 null 会让前端永远等不到结果。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgTaskSpiAdapter extends AbstractEmgSpiAdapter {

    private final ObjectProvider<ITaskSpi> taskSpiProvider;

    /**
     * 构造适配器。
     *
     * @param invoker              SPI 执行器
     * @param compensationRecorder 待补偿登记器
     * @param taskSpiProvider      平台任务契约实现，可缺失
     */
    public EmgTaskSpiAdapter(EmgSpiInvoker invoker, EmgCompensationRecorder compensationRecorder,
                             ObjectProvider<ITaskSpi> taskSpiProvider) {
        super(invoker, compensationRecorder);
        this.taskSpiProvider = taskSpiProvider;
    }

    /**
     * 提交异步任务。
     *
     * @param cmd 任务参数
     * @return 任务 ID
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 平台不可用抛 6032
     */
    public Long submit(TaskSubmitCmd cmd) {
        ITaskSpi spi = spiOrNull(taskSpiProvider);
        if (spi == null) {
            compensationRecorder.record(EmgSpiCallPolicy.TASK.getSpiId(), "异步任务提交", "平台任务契约未装配");
            throw new com.ruoyi.emg.domain.exception.EmgBizException(
                    com.ruoyi.emg.domain.exception.EmgErrorCode.PLATFORM_UNAVAILABLE, "平台任务契约未装配");
        }
        return callOrThrow(EmgSpiCallPolicy.TASK, false, "异步任务提交", () -> spi.submit(cmd));
    }

    /**
     * 查询任务状态。
     *
     * @param taskId 任务 ID
     * @return 任务状态；不存在或平台不可用返回 null
     */
    public TaskStateVO state(Long taskId) {
        ITaskSpi spi = spiOrNull(taskSpiProvider);
        if (spi == null) {
            return null;
        }
        return callOrFallback(EmgSpiCallPolicy.TASK, true, "异步任务状态查询",
                () -> spi.state(taskId), () -> null);
    }
}
