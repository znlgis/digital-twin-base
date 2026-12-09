package com.ruoyi.gis.service;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisTask;
import com.ruoyi.gis.mapper.GisTaskMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 任务服务。
 *
 * <p><b>数据源</b>：GIS 业务表位于 PostgreSQL（A 方案，见 I2 报告 D-2）。
 * 本类所有公开方法都标注 {@code @DataSource(DataSourceType.SLAVE)}，
 * 由 RuoYi 的 DataSourceAspect 在方法执行前切换数据源。</p>
 *
 * <h3>为什么注解必须放在 Service 层</h3>
 * {@code @DataSource} 通过 AOP 切面生效，切面在方法调用前后设置/清理
 * {@code DynamicDataSourceContextHolder}。若放在 Controller 或 Mapper 上，
 * 事务边界与切面顺序会错乱，导致切换到 master 或切换不生效。
 *
 * <h3>跨库约束</h3>
 * 本类不写 RuoYi 系统表，因此不存在跨库事务。若将来出现"写业务表 + 写系统日志"
 * 的需求，必须拆成两个独立事务，不能包在同一个 {@code @Transactional} 里。
 *
 * @author 项目实施组
 */
@Service
public class GisTaskService {

    private final GisTaskMapper taskMapper;

    public GisTaskService(GisTaskMapper taskMapper) {
        this.taskMapper = taskMapper;
    }

    /**
     * 创建任务（PENDING）。
     *
     * @param task 任务
     * @return 任务 ID
     */
    @DataSource(DataSourceType.SLAVE)
    @Transactional(rollbackFor = Exception.class)
    public Long create(GisTask task) {
        if (task.getTaskType() == null) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "taskType 不能为空");
        }
        task.setStatus("PENDING");
        task.setProgress(0);
        task.setRetryCount(0);
        task.setCancelFlag("0");
        taskMapper.insertTask(task);
        return task.getTaskId();
    }

    /**
     * 按 ID 查询任务。
     *
     * @param taskId 任务 ID
     * @return 任务；不存在返回 null
     */
    @DataSource(DataSourceType.SLAVE)
    public GisTask getById(Long taskId) {
        return taskMapper.selectTaskById(taskId);
    }

    /**
     * 请求取消。
     *
     * @param taskId 任务 ID
     * @return true 表示取消请求已受理
     */
    @DataSource(DataSourceType.SLAVE)
    public boolean cancel(Long taskId) {
        return taskMapper.requestCancel(taskId) > 0;
    }

    /**
     * 重试任务（仅 FAILED/CANCELED，且未超过 3 次）。
     *
     * @param taskId 任务 ID
     * @return true 表示已重置为 PENDING
     */
    @DataSource(DataSourceType.SLAVE)
    public boolean retry(Long taskId) {
        return taskMapper.retryTask(taskId) > 0;
    }

    /**
     * 按状态统计任务数（运维与自检用）。
     *
     * @param status 状态
     * @return 数量
     */
    @DataSource(DataSourceType.SLAVE)
    public int countByStatus(String status) {
        return taskMapper.countByStatus(status);
    }

    /**
     * 分页查询任务（API-402）。
     *
     * @param taskType 类型过滤
     * @param status   状态过滤
     * @param pageNum  页码（从 1 起）
     * @param pageSize 每页条数（上限 200，§1.4.3）
     * @return 分页结果（rows + total）
     */
    @DataSource(DataSourceType.SLAVE)
    public java.util.Map<String, Object> selectTaskPage(String taskType, String status,
                                                        int pageNum, int pageSize) {
        if (pageSize > 200) {
            throw new com.ruoyi.gis.common.GisBizException(
                    com.ruoyi.gis.common.GisErrorCode.PAGE_INVALID, "pageSize 上限为 200");
        }
        int pn = Math.max(1, pageNum);
        int ps = Math.max(1, pageSize);
        int offset = (pn - 1) * ps;
        java.util.List<GisTask> rows = taskMapper.selectTaskPage(taskType, status, offset, ps);
        int total = taskMapper.countTask(taskType, status);
        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("rows", rows);
        result.put("total", total);
        result.put("pageNum", pn);
        result.put("pageSize", ps);
        return result;
    }

    /**
     * 拉取待执行任务（供自检与运维手动触发）。
     *
     * @param types 类型白名单
     * @param batch 批量
     * @return 任务列表
     */
    @DataSource(DataSourceType.SLAVE)
    public List<GisTask> pickPending(List<String> types, int batch) {
        return taskMapper.pickPendingTasks(types, batch);
    }
}
