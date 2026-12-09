package com.ruoyi.gis.task;

/**
 * 任务超时异常。
 *
 * <p>检查点发现执行时长超过类型阈值时抛出，对应错误码 2024。
 * 派发器负责 kill 子进程（外部命令场景）并置 FAILED。</p>
 *
 * @author 项目实施组
 */
public class TaskTimeoutException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** 触发超时的检查点名称 */
    private final String stage;

    public TaskTimeoutException(String stage) {
        super("任务执行超时：" + stage);
        this.stage = stage;
    }

    public String getStage() {
        return stage;
    }
}
