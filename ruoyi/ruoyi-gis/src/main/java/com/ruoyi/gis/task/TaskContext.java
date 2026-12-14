package com.ruoyi.gis.task;

import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisTaskLog;
import com.ruoyi.gis.mapper.GisTaskLogMapper;
import com.ruoyi.gis.mapper.GisTaskMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

/**
 * 任务上下文。
 *
 * <p>依据：详细设计 §8.2.3（进度上报与取消检查点）。处理器通过本类上报进度、
 * 响应取消与超时，不直接操作 Mapper。</p>
 *
 * <h3>检查点约定</h3>
 * 长任务固定在六个位置调用 {@link #checkpoint(String)}：
 * 解包完成、读取元信息完成、每批次写入完成、外部命令启动前、外部命令结束后、
 * 产物迁移完成。取消或超时只在检查点生效，处理器继续执行到下一个检查点，
 * <b>避免硬杀外部进程产生半成品</b>。
 *
 * <h3>进度节流</h3>
 * 按 5 个百分点节流写库，避免每要素一次 update 打满数据库。
 *
 * @author 项目实施组
 */
public class TaskContext {

    private static final Logger log = LoggerFactory.getLogger(TaskContext.class);

    /** 进度上报节流阈值（百分点） */
    private static final int PROGRESS_STEP = 5;

    private final Long taskId;
    private final TaskType taskType;
    private final String paramsJson;
    private final Path workDir;
    private final GisTaskMapper taskMapper;
    private final GisTaskLogMapper taskLogMapper;
    private final Instant startAt = Instant.now();

    /** 上次上报的进度值，用于节流 */
    private int lastReported = -PROGRESS_STEP;
    /** 当前进度 */
    private int progress;

    public TaskContext(Long taskId, TaskType taskType, String paramsJson,
                       Path workDir, GisTaskMapper taskMapper, GisTaskLogMapper taskLogMapper) {
        this.taskId = taskId;
        this.taskType = taskType;
        this.paramsJson = paramsJson;
        this.workDir = workDir;
        this.taskMapper = taskMapper;
        this.taskLogMapper = taskLogMapper;
    }

    /**
     * 追加一行任务日志（供 API-403 日志尾部读取）。
     *
     * <p><b>为什么不只打 SLF4J</b>：SLF4J 写到容器 stdout，用户在前端看不到；
     * API-403 要按 taskId 返回日志尾部，必须有落库的行。</p>
     *
     * <p><b>为什么吞异常</b>：日志写失败不能中断任务本身——这条与进度上报同一原则，
     * 任务跑完比任务日志完整更重要（日志缺失可人工排查，任务中断不可挽回）。</p>
     *
     * @param level   级别：INFO / WARN / ERROR
     * @param step    阶段名
     * @param content 内容
     */
    public void log(String level, String step, String content) {
        log.info("[task {}] {} {} {}", taskId, level, step, content);
        if (taskLogMapper == null) {
            return;
        }
        try {
            GisTaskLog row = new GisTaskLog();
            row.setTaskId(taskId);
            row.setLogLevel(level == null ? "INFO" : level);
            row.setStep(step);
            row.setContent(content);
            taskLogMapper.insertLog(row);
        } catch (RuntimeException e) {
            log.warn("任务 {} 日志落库失败：{}", taskId, e.getMessage());
        }
    }

    /**
     * 上报进度，按 5 个百分点节流（100% 必定上报）。
     *
     * @param percent 进度 0—100
     * @param step    当前步骤描述
     */
    public void progress(int percent, String step) {
        this.progress = Math.max(0, Math.min(100, percent));
        if (this.progress - lastReported < PROGRESS_STEP && this.progress < 100) {
            return;
        }
        lastReported = this.progress;
        try {
            taskMapper.updateProgress(taskId, this.progress, step);
        } catch (RuntimeException e) {
            // 进度上报失败不应中断任务本身
            log.warn("任务 {} 进度上报失败：{}", taskId, e.getMessage());
        }
    }

    /**
     * 检查点：响应取消与超时。
     *
     * @param stage 当前阶段名称
     * @throws TaskCanceledException 已请求取消
     * @throws TaskTimeoutException  执行超时
     */
    public void checkpoint(String stage) {
        String cancelFlag = taskMapper.selectCancelFlag(taskId);
        if ("1".equals(cancelFlag)) {
            throw new TaskCanceledException(stage);
        }
        long elapsedMinutes = Duration.between(startAt, Instant.now()).toMinutes();
        if (elapsedMinutes > taskType.getTimeoutMinutes()) {
            throw new TaskTimeoutException(stage);
        }
        progress(progress, stage);
    }

    /**
     * 检查点：仅检查取消（用于外部命令之间的细粒度响应）。
     *
     * @param stage 阶段名称
     * @throws TaskCanceledException 已请求取消
     */
    public void checkpointCancelOnly(String stage) {
        String cancelFlag = taskMapper.selectCancelFlag(taskId);
        if ("1".equals(cancelFlag)) {
            throw new TaskCanceledException(stage);
        }
    }

    /**
     * 超时阈值（分钟）。
     *
     * @return 分钟数
     */
    public int timeoutMinutes() {
        return taskType.getTimeoutMinutes();
    }

    public Long getTaskId() {
        return taskId;
    }

    public TaskType getTaskType() {
        return taskType;
    }

    public String getParamsJson() {
        return paramsJson;
    }

    public Path getWorkDir() {
        return workDir;
    }

    public int getProgress() {
        return progress;
    }

    /**
     * 构造任务异常（统一错误码）。
     *
     * @param code   错误码
     * @param detail 细节
     * @return 业务异常
     */
    public RuntimeException fail(GisErrorCode code, String detail) {
        return new com.ruoyi.gis.common.GisBizException(code, detail);
    }
}