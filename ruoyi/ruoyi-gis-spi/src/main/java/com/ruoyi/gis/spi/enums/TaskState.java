package com.ruoyi.gis.spi.enums;

/**
 * 任务状态（契约层视图，与平台内部 TaskStatus 解耦）。
 *
 * @author 项目实施组
 */
public enum TaskState {

    /** 排队中 */
    PENDING,
    /** 执行中 */
    RUNNING,
    /** 成功 */
    SUCCESS,
    /** 失败 */
    FAILED,
    /** 已取消 */
    CANCELED
}
