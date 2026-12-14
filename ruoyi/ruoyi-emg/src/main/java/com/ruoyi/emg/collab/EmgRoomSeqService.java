package com.ruoyi.emg.collab;

import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.mapper.EmgRoomEventMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 房间内单调递增序号分配器。
 *
 * <p>依据：详设 V1.0 §3.3「消息序号由房间维度单调递增，存于 Redis 的 Hash 中，字段为 seq」
 * 与 §3.4 表 3-4 的 {@code emg:room:{roomNo}:seq}。序号同时用于实时消息排序与留痕唯一键
 * （§5.5 uk_emg_plot_log_seq），因此它必须满足三条：</p>
 *
 * <ol>
 *   <li><b>单调</b>：同一房间内严格递增，客户端才能用「等于 lastSeq+1」判断是否需要补拉；</li>
 *   <li><b>不回退</b>：Redis 被清空或重启后不能从 1 重来，否则与库内已有 seq_no 冲突；</li>
 *   <li><b>可降级</b>：Redis 不可用时业务不能整体停摆，允许退化为单实例内存计数（明确告警）。</li>
 * </ol>
 *
 * <h3>为什么首次取号要回填数据库最大序号</h3>
 * 只做 {@code INCR} 时，key 过期（房间有效期到期）或 Redis 重启会让计数从 1 重新开始，
 * 与 emg_plot_log 里已有的 seq_no 撞唯一索引，表现为「房间突然不能标绘」。
 * 因此首次取号（INCR 结果为 1）时先用 {@code selectMaxSeq} 把计数推进到库内最大值，
 * 这条规则同时覆盖「新建房间」与「Redis 丢数据」两种场景。</p>
 *
 * <h3>为什么 Redis 加锁不采用 SETNX</h3>
 * 序号分配是单 key 原子自增，{@code INCR} 本身已原子，不需要额外锁；
 * 引入锁只会多一次往返与一类死锁风险。</p>
 *
 * <h3>降级口径</h3>
 * Redis 不可用（连不上、超时）时退化为进程内 {@link AtomicLong}，并打 WARN 日志。
 * 该退化<b>仅适用于单实例部署</b>；多实例下会出现两实例各自从库内最大值开始计数，
 * 由唯一索引兜底报冲突，业务表现为偶发失败。部署说明中已列为 P5 必须消除的约束。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgRoomSeqService {

    private static final Logger log = LoggerFactory.getLogger(EmgRoomSeqService.class);

    /** Redis key 模板，与详设 §3.4 表 3-4 一致 */
    private static final String SEQ_KEY = "emg:room:%s:seq";

    /** Redis key 有效期：与房间有效期一致（上限 24 小时），防止关闭的房间长期占 key */
    private static final Duration SEQ_TTL = Duration.ofHours(24);

    private final StringRedisTemplate redisTemplate;

    private final EmgRoomEventMapper eventMapper;

    /** 降级用本地计数：roomNo -> 当前已发出的最大序号 */
    private final ConcurrentHashMap<String, AtomicLong> localSeq = new ConcurrentHashMap<>();

    /**
     * 构造分配器。
     *
     * @param redisTemplateProvider Redis 模板的可选提供者；平台未装配 Redis 时为空（ObjectProvider 允许缺省）
     * @param eventMapper           事件 Mapper，用于回填库内最大序号
     */
    public EmgRoomSeqService(ObjectProvider<StringRedisTemplate> redisTemplateProvider,
                             EmgRoomEventMapper eventMapper) {
        this.redisTemplate = redisTemplateProvider.getIfAvailable();
        this.eventMapper = eventMapper;
    }

    /**
     * 取下一个序号。
     *
     * @param roomNo 房间号
     * @param roomId 房间 ID，用于回填库内最大序号
     * @return 从 1 开始严格递增的序号
     * @throws EmgBizException 序号服务不可用（本地计数也被破坏时）抛 6032
     */
    public long nextSeq(String roomNo, Long roomId) {
        if (roomNo == null || roomNo.isBlank() || roomId == null) {
            throw new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE, "序号分配参数不完整");
        }
        if (redisTemplate != null) {
            try {
                return nextSeqFromRedis(roomNo, roomId);
            } catch (RuntimeException e) {
                log.warn("Redis 序号不可用，降级为本地计数：roomNo={}, cause={}", roomNo, e.getMessage());
            }
        }
        return nextSeqFromLocal(roomNo, roomId);
    }

    /**
     * 读取房间当前最大序号（补拉与握手用）。
     *
     * <p>以数据库为准而不是读 Redis：补拉区间来自留痕表，若用 Redis 的值，
     * 客户端会拿到一个「比库里大」的 maxSeq，然后一直等一条永远不会出现的事件。</p>
     *
     * @param roomId 房间 ID
     * @return 最大序号，无事件返回 0
     */
    public long currentMaxSeq(Long roomId) {
        if (roomId == null) {
            return 0L;
        }
        return EmgDataSourceContext.runOnSlave(() -> eventMapper.selectMaxSeq(roomId));
    }

    /**
     * 清理房间序号（房间关闭/删除后调用）。
     *
     * @param roomNo 房间号
     */
    public void clear(String roomNo) {
        localSeq.remove(roomNo);
        if (redisTemplate != null) {
            try {
                redisTemplate.delete(String.format(SEQ_KEY, roomNo));
            } catch (RuntimeException e) {
                log.warn("清理 Redis 序号失败：roomNo={}, cause={}", roomNo, e.getMessage());
            }
        }
    }

    /**
     * Redis 路径取号。
     *
     * @param roomNo 房间号
     * @param roomId 房间 ID
     * @return 序号
     */
    private long nextSeqFromRedis(String roomNo, Long roomId) {
        String key = String.format(SEQ_KEY, roomNo);
        Long seq = redisTemplate.opsForValue().increment(key);
        if (seq == null) {
            throw new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE, "Redis 序号自增失败");
        }
        if (seq == 1L) {
            // 首次取号：用库内最大序号+1 作为起点，避免 Redis 丢数据后与库内 seq 冲突
            long dbMax = currentMaxSeq(roomId);
            if (dbMax > 0) {
                redisTemplate.opsForValue().set(key, String.valueOf(dbMax + 1), SEQ_TTL);
            } else {
                redisTemplate.expire(key, SEQ_TTL.toSeconds(), TimeUnit.SECONDS);
            }
            return dbMax + 1;
        }
        return seq;
    }

    /**
     * 本地降级路径取号。
     *
     * @param roomNo 房间号
     * @param roomId 房间 ID
     * @return 序号
     */
    private long nextSeqFromLocal(String roomNo, Long roomId) {
        AtomicLong counter = localSeq.computeIfAbsent(roomNo, k -> new AtomicLong(currentMaxSeq(roomId)));
        long next = counter.incrementAndGet();
        if (next <= 0) {
            throw new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE, "本地序号计数异常");
        }
        return next;
    }

    /**
     * 容器关闭时清理本地状态。
     *
     * <p>本地计数是进程内状态，重启即失；这里只做显式清理，避免测试或热部署时残留
     * 影响下一次取号（内存泄漏本身不构成问题，房间数量受限于有效期）。</p>
     */
    @PreDestroy
    public void shutdown() {
        localSeq.clear();
    }
}
