package com.ruoyi.gis.task;

import java.util.Set;

/**
 * 任务状态。
 *
 * <p>依据：详细设计 §8.2.1 表 8-2。全部异步操作共用同一套状态机，
 * 状态只有五个，迁移由条件更新保证并发安全。</p>
 *
 * @author 项目实施组
 */
public enum TaskStatus {

    /** 排队中 */
    PENDING,
    /** 执行中 */
    RUNNING,
    /** 成功 */
    SUCCESS,
    /** 失败 */
    FAILED,
    /** 已取消 */
    CANCELED;

    /** 终态集合：终态任务不可再次迁移（除显式重试外） */
    private static final Set<TaskStatus> TERMINAL = Set.of(SUCCESS, FAILED, CANCELED);

    /**
     * 是否终态。
     *
     * @return true 表示终态
     */
    public boolean isTerminal() {
        return this == SUCCESS || this == FAILED || this == CANCELED;
    }

    /**
     * 是否允许被重试。成功任务不允许重试；失败与取消可为重试。
     *
     * @return true 表示可重试
     */
    public boolean isRetryable() {
        return this == FAILED || this == CANCELED;
    }

    /**
     * 判断是否为终态枚举值。
     *
     * @param status 状态
     * @return true 表示终态
     */
    public static boolean isTerminal(TaskStatus status) {
        return status != null && TERMINAL.contains(status);
    }
}
