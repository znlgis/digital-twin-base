package com.ruoyi.gis.task;

/**
 * 任务取消异常。
 *
 * <p>检查点发现取消标记时抛出，由派发器统一处理为 CANCELED 终态并清理中间产物。</p>
 *
 * @author 项目实施组
 */
public class TaskCanceledException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** 触发取消的检查点名称 */
    private final String stage;

    public TaskCanceledException(String stage) {
        super("任务在检查点被取消：" + stage);
        this.stage = stage;
    }

    public String getStage() {
        return stage;
    }
}
