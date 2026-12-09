package com.ruoyi.gis.task;

/**
 * 任务处理器契约。
 *
 * <p>新增任务类型只需实现本接口并注册为 Spring Bean，不改派发器。
 * 处理器内禁止访问 HTTP 上下文（由 ArchUnit 规则约束）。</p>
 *
 * <p>实现要求：</p>
 * <ul>
 *   <li>长任务必须在六个固定位置调用 {@link TaskContext#checkpoint(String)}：
 *       解包完成、读取元信息完成、每批次写入完成、外部命令启动前、
 *       外部命令结束后、产物迁移完成；</li>
 *   <li>进度用 {@link TaskContext#progress(int, String)} 上报，按 5 个百分点节流；</li>
 *   <li>可预期的业务失败抛 {@code GisBizException}，由派发器写入 error_code。</li>
 * </ul>
 *
 * @author 项目实施组
 */
public interface TaskHandler {

    /**
     * 本处理器支持的任务类型。
     *
     * @return 任务类型
     */
    TaskType supportType();

    /**
     * 执行任务。
     *
     * @param context 任务上下文（含任务 ID、参数、工作目录、进度与检查点）
     * @throws Exception 执行失败；派发器会按可重试性决定是否允许人工重试
     */
    void handle(TaskContext context) throws Exception;
}
