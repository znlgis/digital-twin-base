package com.ruoyi.gis.spi.dto;

/**
 * 任务状态出参（SPI-09 出参）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class TaskStateVO {

    /** 任务 ID */
    private final Long taskId;
    /** 任务类型 */
    private final String taskType;
    /** 状态：PENDING / RUNNING / SUCCESS / FAILED / CANCELED */
    private final String state;
    /** 进度百分比 0—100 */
    private final Integer progress;
    /** 最新消息 */
    private final String message;
    /** 失败错误码 */
    private final String errorCode;

    public TaskStateVO(Long taskId, String taskType, String state, Integer progress, String message, String errorCode) {
        if (taskId == null) { throw new IllegalArgumentException("taskId 不能为空"); }
        if (taskType == null || taskType.isEmpty()) { throw new IllegalArgumentException("taskType 不能为空"); }
        if (state == null || state.isEmpty()) { throw new IllegalArgumentException("state 不能为空"); }
        this.taskId = taskId;
        this.taskType = taskType;
        this.state = state;
        this.progress = progress;
        this.message = message;
        this.errorCode = errorCode;
    }

    public Long getTaskId() { return taskId; }
    public String getTaskType() { return taskType; }
    public String getState() { return state; }
    public Integer getProgress() { return progress; }
    public String getMessage() { return message; }
    public String getErrorCode() { return errorCode; }
}
