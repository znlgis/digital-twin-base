package com.ruoyi.gis.spi.impl;

import com.ruoyi.gis.domain.GisTask;
import com.ruoyi.gis.service.GisTaskService;
import com.ruoyi.gis.spi.ITaskSpi;
import com.ruoyi.gis.spi.dto.TaskStateVO;
import com.ruoyi.gis.spi.dto.TaskSubmitCmd;
import org.springframework.stereotype.Service;

/**
 * SPI-09 异步任务契约实现。
 *
 * <p>委托 {@link GisTaskService}，与 REST 任务接口共用同一张任务表与派发器；
 * 任务由 {@code gis-task-worker} 拉取执行，业务不阻塞等待（V1.2 §3.11.2）。</p>
 *
 * @author 项目实施组
 */
@Service
public class TaskSpiImpl implements ITaskSpi {

    private final GisTaskService taskService;

    public TaskSpiImpl(GisTaskService taskService) {
        this.taskService = taskService;
    }

    @Override
    public Long submit(TaskSubmitCmd cmd) {
        GisTask task = new GisTask();
        task.setTaskType(cmd.getTaskType());
        task.setParamsJson(cmd.getParams() == null ? null
                : com.alibaba.fastjson2.JSON.toJSONString(cmd.getParams()));
        return SpiExceptionMapper.call(() -> taskService.create(task));
    }

    @Override
    public TaskStateVO state(Long taskId) {
        GisTask task = SpiExceptionMapper.call(() -> taskService.getById(taskId));
        if (task == null) {
            return null;
        }
        return new TaskStateVO(task.getTaskId(), task.getTaskType(), task.getStatus(),
                task.getProgress(), task.getMessage(),
                task.getErrorCode() == null ? null : String.valueOf(task.getErrorCode()));
    }
}