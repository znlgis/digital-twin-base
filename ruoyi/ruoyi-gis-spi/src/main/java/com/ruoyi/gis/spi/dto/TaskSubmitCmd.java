package com.ruoyi.gis.spi.dto;

import java.util.Map;
import java.util.Collections;

/**
 * 异步任务提交入参（SPI-09 ITaskSpi#submit）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class TaskSubmitCmd {

    /** 任务类型（平台枚举名） */
    private final String taskType;
    /** 业务幂等键 */
    private final String bizKey;
    /** 任务参数 */
    private final Map<String, Object> params;

    public TaskSubmitCmd(String taskType, String bizKey, Map<String, Object> params) {
        if (taskType == null || taskType.isEmpty()) { throw new IllegalArgumentException("taskType 不能为空"); }
        this.taskType = taskType;
        this.bizKey = bizKey;
        this.params = params == null ? java.util.Collections.emptyMap() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(params));
    }

    public String getTaskType() { return taskType; }
    public String getBizKey() { return bizKey; }
    public Map<String, Object> getParams() { return params; }
}
