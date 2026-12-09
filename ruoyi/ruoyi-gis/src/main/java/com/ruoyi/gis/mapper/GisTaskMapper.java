package com.ruoyi.gis.mapper;

import com.ruoyi.gis.domain.GisTask;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 任务 Mapper（PostgreSQL）。
 *
 * <p><b>数据源</b>：本 Mapper 操作 gis_task 表，位于 PostgreSQL；调用方须在
 * Service 层用 {@code @DataSource(DataSourceType.SLAVE)} 切换（见 I2 报告 D-2 A 方案）。</p>
 *
 * <p>所有状态迁移使用条件更新（{@code WHERE status = ?}），保证多 worker 副本下的并发安全。</p>
 *
 * @author 项目实施组
 */
public interface GisTaskMapper {

    /**
     * 拉取并占位待执行任务。
     *
     * <p>用 PostgreSQL 的 {@code FOR UPDATE SKIP LOCKED} 一条语句完成"取任务 + 置 RUNNING"，
     * 天然支持多副本，不需要分布式锁（详细设计 §8.2.2 代码 8-1）。</p>
     *
     * @param types 任务类型白名单
     * @param batch 批量大小
     * @return 已置为 RUNNING 的任务列表
     */
    List<GisTask> pickPendingTasks(@Param("types") List<String> types, @Param("batch") int batch);

    /**
     * 按 ID 查询。
     *
     * @param taskId 任务 ID
     * @return 任务
     */
    GisTask selectTaskById(@Param("taskId") Long taskId);

    /**
     * 更新进度（条件更新：仅 RUNNING 状态生效）。
     *
     * @param taskId   任务 ID
     * @param progress 进度 0—100
     * @param step     当前步骤
     * @return 影响行数
     */
    int updateProgress(@Param("taskId") Long taskId,
                       @Param("progress") int progress,
                       @Param("step") String step);

    /**
     * 标记成功（条件更新：仅 RUNNING 状态生效）。
     *
     * @param taskId 任务 ID
     * @return 影响行数
     */
    int markSuccess(@Param("taskId") Long taskId);

    /**
     * 标记失败（条件更新：仅 RUNNING 状态生效）。
     *
     * @param taskId    任务 ID
     * @param errorCode 业务错误码
     * @param message   错误信息
     * @return 影响行数
     */
    int markFailed(@Param("taskId") Long taskId,
                   @Param("errorCode") Integer errorCode,
                   @Param("message") String message);

    /**
     * 标记取消（条件更新：仅 RUNNING 状态生效）。
     *
     * @param taskId 任务 ID
     * @return 影响行数
     */
    int markCanceled(@Param("taskId") Long taskId);

    /**
     * 查询取消标记。
     *
     * @param taskId 任务 ID
     * @return '1' 表示已请求取消
     */
    String selectCancelFlag(@Param("taskId") Long taskId);

    /**
     * 请求取消（PENDING 直接置 CANCELED；RUNNING 仅置 cancel_flag 由 worker 在检查点处理）。
     *
     * @param taskId 任务 ID
     * @return 影响行数
     */
    int requestCancel(@Param("taskId") Long taskId);

    /**
     * 重试：FAILED/CANCELED → PENDING，retry_count 自增（超过 3 次拒绝）。
     *
     * @param taskId 任务 ID
     * @return 影响行数；0 表示状态不允许或超过重试上限
     */
    int retryTask(@Param("taskId") Long taskId);

    /**
     * 统计指定状态的任务数（运维与测试用）。
     *
     * @param status 状态
     * @return 数量
     */
    int countByStatus(@Param("status") String status);

    /**
     * 分页查询任务（API-402）。
     *
     * @param taskType 类型过滤（可选）
     * @param status   状态过滤（可选）
     * @param offset   偏移
     * @param limit    条数
     * @return 任务列表
     */
    java.util.List<GisTask> selectTaskPage(@Param("taskType") String taskType,
                                          @Param("status") String status,
                                          @Param("offset") int offset,
                                          @Param("limit") int limit);

    /**
     * 统计任务总数（与 selectTaskPage 同条件）。
     *
     * @param taskType 类型过滤（可选）
     * @param status   状态过滤（可选）
     * @return 总数
     */
    int countTask(@Param("taskType") String taskType, @Param("status") String status);

    /**
     * 插入任务（创建入口）。
     *
     * @param task 任务
     * @return 影响行数
     */
    int insertTask(GisTask task);
}
