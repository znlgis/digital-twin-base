package com.ruoyi.gis.task;

import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.framework.datasource.DynamicDataSourceContextHolder;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisTask;
import com.ruoyi.gis.mapper.GisTaskLogMapper;
import com.ruoyi.gis.mapper.GisTaskMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 任务派发器（worker 角色）。
 *
 * <p>依据：详细设计 §8.2.2（任务拉取与并发控制）、§3.1（app/worker 同镜像不同角色）。
 * 只在 {@code gis.role=worker} 时装配，app 角色不加载。</p>
 *
 * <h3>并发模型</h3>
 * <ul>
 *   <li>拉取用 {@code FOR UPDATE SKIP LOCKED}，多 worker 副本天然不抢同一任务；</li>
 *   <li>按任务类型分配独立信号量，控制各类型并发配额（避免 CPU 型任务饿死 IO 型）；</li>
 *   <li>执行池最大线程数与外部进程池取小，配额之和可大于池容量，超出部分排队。</li>
 * </ul>
 *
 * <h3>失败处理</h3>
 * 处理器抛 {@link TaskCanceledException} → CANCELED；抛
 * {@link TaskTimeoutException} → FAILED(2024)；其它异常 → FAILED，错误码取
 * {@code GisBizException} 携带的业务码，缺省 2003。
 *
 * @author 项目实施组
 */
@Component
@Conditional(WorkerRoleCondition.class)
public class TaskDispatcher {

    private static final Logger log = LoggerFactory.getLogger(TaskDispatcher.class);

    /** 执行池最大线程数（设计约束：与外部进程池 4 取小） */
    private static final int POOL_SIZE = 4;
    /** 单次拉取批量 */
    private static final int PICK_BATCH = 8;

    private final GisTaskMapper taskMapper;
    /** 任务日志 Mapper（API-403 日志尾部） */
    private final GisTaskLogMapper taskLogMapper;
    /** 类型 → 处理器 */
    private final Map<TaskType, TaskHandler> handlers;
    /** 类型 → 并发信号量 */
    private final Map<TaskType, Semaphore> permits;
    /** 执行池 */
    private final ExecutorService pool;

    /** 任务工作目录根（相对 /data 下的 tasks） */
    private final Path workRoot = Paths.get(System.getProperty("gis.data.root", "/data"), "tasks");

    public TaskDispatcher(GisTaskMapper taskMapper, GisTaskLogMapper taskLogMapper,
                          List<TaskHandler> handlerList) {
        this.taskMapper = taskMapper;
        this.taskLogMapper = taskLogMapper;
        this.handlers = handlerList.stream()
                .collect(Collectors.toMap(TaskHandler::supportType, Function.identity(), (a, b) -> a));
        this.permits = new ConcurrentHashMap<>();
        for (TaskType type : TaskType.values()) {
            permits.put(type, new Semaphore(type.getConcurrency()));
        }
        this.pool = Executors.newFixedThreadPool(POOL_SIZE, r -> {
            Thread t = new Thread(r, "gis-task-worker");
            t.setDaemon(true);
            return t;
        });
        log.info("任务派发器已启动：处理器 {} 个，执行池 {} 线程", handlers.size(), POOL_SIZE);
    }

    /**
     * 定时拉取待执行任务。
     *
     * <p>拉取频率 3 秒；一次最多 8 条，按类型配额分发到执行池。</p>
     */
    @Scheduled(fixedDelay = 3000L, initialDelay = 5000L)
    public void dispatch() {
        List<String> supported = new ArrayList<>();
        handlers.keySet().forEach(t -> supported.add(t.name()));
        if (supported.isEmpty()) {
            return;
        }
        // 【关键】@Scheduled 方法在 Spring 调度线程池中执行，同样没有数据源上下文；
        // 不显式切换会落到 master（MySQL），导致 PostgreSQL 方言的 SQL 解析失败
        String previous = DynamicDataSourceContextHolder.getDataSourceType();
        DynamicDataSourceContextHolder.setDataSourceType(DataSourceType.SLAVE.name());
        try {
            List<GisTask> tasks = taskMapper.pickPendingTasks(supported, PICK_BATCH);
            for (GisTask task : tasks) {
                TaskType type = TaskType.valueOf(task.getTaskType());
                Semaphore permit = permits.get(type);
                // 配额已满时不占位，让任务留在 RUNNING 等待下一轮（由未执行计数兜底）
                if (!permit.tryAcquire()) {
                    log.debug("任务 {} 类型 {} 配额已满，等待下一轮", task.getTaskId(), type);
                    continue;
                }
                pool.submit(() -> {
                    try {
                        execute(task, type);
                    } finally {
                        permit.release();
                    }
                });
            }
        } catch (RuntimeException e) {
            log.error("任务拉取失败：{}", e.getMessage(), e);
        } finally {
            if (previous == null) {
                DynamicDataSourceContextHolder.clearDataSourceType();
            } else {
                DynamicDataSourceContextHolder.setDataSourceType(previous);
            }
        }
    }

    /**
     * 执行单个任务并落终态。
     *
     * @param task 已置 RUNNING 的任务
     * @param type 任务类型
     */
    private void execute(GisTask task, TaskType type) {
        // 【关键】@DataSource 是 ThreadLocal 语义，任务在线程池中执行时拿不到
        // 调度线程上的上下文，必须在这里显式压栈，否则 Mapper 会落到 master（MySQL），
        // 而 gis_task / gis_layer / lyr_* 全在 PostgreSQL。
        String previous = DynamicDataSourceContextHolder.getDataSourceType();
        DynamicDataSourceContextHolder.setDataSourceType(DataSourceType.SLAVE.name());
        try {
            doExecute(task, type);
        } finally {
            if (previous == null) {
                DynamicDataSourceContextHolder.clearDataSourceType();
            } else {
                DynamicDataSourceContextHolder.setDataSourceType(previous);
            }
        }
    }

    /**
     * 执行任务主体（数据源上下文已切换为 SLAVE）。
     *
     * @param task 任务
     * @param type 类型
     */
    private void doExecute(GisTask task, TaskType type) {
        Long taskId = task.getTaskId();
        TaskHandler handler = handlers.get(type);
        if (handler == null) {
            taskMapper.markFailed(taskId, GisErrorCode.INTERNAL_ERROR.getCode(), "未找到任务处理器：" + type);
            return;
        }
        Path workDir = workRoot.resolve(String.valueOf(taskId));
        TaskContext context = new TaskContext(taskId, type, task.getParamsJson(), workDir, taskMapper, taskLogMapper);
        try {
            handler.handle(context);
            taskMapper.markSuccess(taskId);
            log.info("任务 {}（{}）执行成功", taskId, type);
        } catch (TaskCanceledException e) {
            taskMapper.markCanceled(taskId);
            log.info("任务 {}（{}）已取消，检查点：{}", taskId, type, e.getStage());
        } catch (TaskTimeoutException e) {
            taskMapper.markFailed(taskId, GisErrorCode.TASK_EXECUTE_TIMEOUT.getCode(),
                    "执行超时，检查点：" + e.getStage());
            log.warn("任务 {}（{}）超时，检查点：{}", taskId, type, e.getStage());
        } catch (com.ruoyi.gis.common.GisBizException e) {
            taskMapper.markFailed(taskId, e.getErrorCode().getCode(), e.resolveMessage());
            log.warn("任务 {}（{}）业务失败：{}", taskId, type, e.resolveMessage());
        } catch (Exception e) {
            markFailedSafely(taskId, GisErrorCode.TASK_EXECUTE_FAILED.getCode(),
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            log.error("任务 {}（{}）执行异常", taskId, type, e);
        } catch (Throwable t) {
            // 【为什么必须单独抓 Throwable】Error（OutOfMemoryError、NoClassDefFoundError、
            // StackOverflowError 等）不是 Exception 的子类，上面的 catch 抓不到。
            // 后果是执行线程直接死亡、任务永远停在 RUNNING：既没有 markFailed，
            // 也没有任何日志——排查时看到的就是「进度卡在某个百分比、什么线索都没有」。
            // 联调时 BIM 转换就踩了这个坑：progress 已写到 30，
            // 之后 gis-task-worker 线程消失、日志空白、任务永远 RUNNING。
            markFailedSafely(taskId, GisErrorCode.INTERNAL_ERROR.getCode(),
                    t.getClass().getName() + "：" + (t.getMessage() == null ? "" : t.getMessage()));
            log.error("任务 {}（{}）执行发生 Error（任务已置 FAILED）", taskId, type, t);
        }
    }

    /**
     * 安全地落失败态：markFailed 自身失败时也要留下日志。
     *
     * <p><b>为什么单独抽出来</b>：终态回写写在 catch 块里，一旦它自己抛异常，
     * 后面的 {@code log.error} 就不会执行——表现为"任务卡住但日志全无"，
     * 这是最难排查的一类失败（联调时 BIM 任务正是如此）。
     * 把回写包成"失败也只记日志"，保证异常现场一定能留下痕迹。</p>
     *
     * @param taskId    任务 ID
     * @param errorCode 错误码
     * @param message   失败原因
     */
    private void markFailedSafely(Long taskId, int errorCode, String message) {
        try {
            taskMapper.markFailed(taskId, errorCode, message);
        } catch (RuntimeException e) {
            log.error("任务 {} 失败态回写失败（任务可能停留在 RUNNING）：{}", taskId, e.getMessage(), e);
        }
    }

    /**
     * 关闭执行池，等待在途任务收敛。
     */
    @PreDestroy
    public void shutdown() {
        pool.shutdown();
        try {
            if (!pool.awaitTermination(30, TimeUnit.SECONDS)) {
                pool.shutdownNow();
            }
        } catch (InterruptedException e) {
            pool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}