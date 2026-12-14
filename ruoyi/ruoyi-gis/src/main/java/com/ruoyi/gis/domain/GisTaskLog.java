package com.ruoyi.gis.domain;

import java.util.Date;

/**
 * 任务日志行（对应表 gis_task_log）。
 *
 * <p>依据：详细设计 §6.8 任务接口（API-403 日志尾部）。
 * 逐行追加，前端「日志」抽屉按 taskId 拉最后 N 行。</p>
 *
 * <p><b>列名对齐真实表</b>：表里是 {@code log_time / step / content}，
 * 不是 {@code create_time / message}——照文档想象写字段会让 Mapper 在运行时才报错，
 * 而单测用的是 Mock Mapper，跑不到 SQL 就发现不了。</p>
 *
 * @author 项目实施组
 */
public class GisTaskLog {

    /** 日志主键 */
    private Long logId;
    /** 任务 ID */
    private Long taskId;
    /** 写入时间 */
    private Date logTime;
    /** 级别：INFO / WARN / ERROR */
    private String logLevel;
    /** 阶段名（如「解包」「写库」） */
    private String step;
    /** 内容 */
    private String content;

    public Long getLogId() { return logId; }
    public void setLogId(Long logId) { this.logId = logId; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public Date getLogTime() { return logTime; }
    public void setLogTime(Date logTime) { this.logTime = logTime; }
    public String getLogLevel() { return logLevel; }
    public void setLogLevel(String logLevel) { this.logLevel = logLevel; }
    public String getStep() { return step; }
    public void setStep(String step) { this.step = step; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
}
