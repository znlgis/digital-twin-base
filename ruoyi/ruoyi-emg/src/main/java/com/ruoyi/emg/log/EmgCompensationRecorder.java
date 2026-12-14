package com.ruoyi.emg.log;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 平台调用失败的待补偿记录器。
 *
 * <p>依据：详设 V1.0 §3.2 表 3-2 的「失败降级」列——多个 SPI 的降级动作都是
 * 「记录待补偿 / 转异步任务后补偿 / 落本地审计队列」。B0 先把这些补偿请求
 * 收敛到一处并留出可观测的队列，P5 再接真正的重试任务（定时调度 + 持久化）。</p>
 *
 * <h3>为什么现在用内存队列</h3>
 * 补偿必须落库才算可靠，但那需要一张补偿表与一个调度器，属 P5 范围。
 * B0 的定位是「地基 + 可观测」：先让每次降级都有统一入口、统一日志、可被测试断言，
 * 后续把 {@link #pending()} 换成读库即可，调用点不变。
 * 队列有上限（默认 500）并按 FIFO 丢弃最旧记录，避免长期运行时无限增长。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgCompensationRecorder {

    private static final Logger log = LoggerFactory.getLogger(EmgCompensationRecorder.class);

    /** 内存队列上限 */
    private static final int MAX_PENDING = 500;

    private final Deque<Compensation> pending = new ConcurrentLinkedDeque<>();

    private final AtomicLong total = new AtomicLong();

    /**
     * 记录一条待补偿。
     *
     * @param spiId    SPI 编号，如 SPI-01
     * @param scenario 业务场景，如「房间初始视图快照」
     * @param detail   失败原因摘要
     */
    public void record(String spiId, String scenario, String detail) {
        Compensation compensation = new Compensation(spiId, scenario, detail, OffsetDateTime.now());
        pending.addLast(compensation);
        while (pending.size() > MAX_PENDING) {
            pending.pollFirst();
        }
        total.incrementAndGet();
        log.warn("平台调用降级，已登记待补偿：spi={}, scenario={}, detail={}", spiId, scenario, detail);
    }

    /**
     * 当前待补偿快照（按登记顺序，最旧在前）。
     *
     * @return 快照列表，无记录返回空集合
     */
    public List<Compensation> pending() {
        return new ArrayList<>(pending);
    }

    /**
     * 累计登记条数（含已被挤出队列的）。
     *
     * @return 累计数
     */
    public long totalRecorded() {
        return total.get();
    }

    /**
     * 清空队列（测试与运维手工处理完后使用）。
     */
    public void clear() {
        pending.clear();
    }

    /**
     * 一条待补偿记录。
     *
     * @param spiId    SPI 编号
     * @param scenario 业务场景
     * @param detail   失败原因摘要
     * @param recordedAt 登记时间
     */
    public record Compensation(String spiId, String scenario, String detail, OffsetDateTime recordedAt) {
    }
}
