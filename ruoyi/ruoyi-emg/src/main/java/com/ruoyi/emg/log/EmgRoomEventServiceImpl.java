package com.ruoyi.emg.log;

import com.ruoyi.emg.collab.EmgDataSourceContext;import com.ruoyi.emg.collab.EmgRoomBroadcaster;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.collab.EmgRoomSeqService;
import com.ruoyi.emg.domain.dto.EmgEventAppendCmd;
import com.ruoyi.emg.domain.entity.EmgPlotLog;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgRoomEventPageVo;
import com.ruoyi.emg.domain.vo.EmgWsEnvelope;
import com.ruoyi.emg.mapper.EmgRoomEventMapper;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 房间事件流服务实现。
 *
 * <p>依据：详设 V1.0 §3.5（写库后广播）、§5.5（留痕即回放数据源）、§6.10（补拉）。
 * 本类是「取号 → 落留痕 → 广播」的唯一实现，成员与房间操作都经它产生事件。</p>
 *
 * <h3>顺序为什么是「先落库、后广播」</h3>
 * 详设 §3.3 要求「先落库，再自增序号，再广播」。B0 的实现是「先取号（含数据库播种）、
 * 再落库、最后广播」：取号本身在同事务内完成，落库成功后才广播。
 * 若先广播后落库，客户端会先收到一条永远补拉不到的事件；这才是「补拉兜底」想避免的场景。</p>
 *
 * <h3>广播在事务内还是事务外</h3>
 * 本方法在事务内调用广播。对 B0 的会话域事件（成员/房间）这是安全的：广播载荷不依赖
 * 事务提交后的状态，且广播失败不影响事务（{@link EmgRoomBroadcaster} 不抛异常）。
 * P3 若引入「广播必须看到已提交数据」的消费方，应改为事务同步回调——届时 append 的返回值
 * （序号）已经可以直接在回调里使用。</p>
 *
 * <p><b>为什么 pull 允许读已关闭房间</b>：回放是关房后的正常需求（复盘、导出），
 * 只要求成员身份；已过期房间同理。真正需要拒绝的是「非成员」与「已被移除」。</p>
 *
 * <p><b>P3 变更</b>：留痕行 → 信封的转换已抽到 {@link EmgEventEnvelopeMapper}，
 * 供补拉与回放共用；本类的 pull 只是调用它，行为与 P2 完全一致。</p>
 *
 * <p><b>数据源</b>：本类不标 {@code @DataSource}，由入口层切换（理由见
 * {@code EmgRoomServiceImpl} 类注释）。{@link #append} 与 {@link #pull} 另外用
 * {@code EmgDataSourceContext#runOnSlave} 包一层：它们是「可能被非入口代码直接调用」的
 * 公开写/读原语（P3 标绘域会直接从自己的 service 调用 append），显式包裹保证
 * 无论调用方是谁都落到业务库，且可重入、不破坏外层上下文。</p>
 *
 * @author 项目实施组
 */
@Service
public class EmgRoomEventServiceImpl implements EmgRoomEventService {

    /** 补拉单次硬上限，与详设 §6.10 一致 */
    private static final int MAX_PULL_LIMIT = 1000;

    /** 补拉默认条数，取 §14.3 emg.log.replay-batch 默认值 */
    private static final int DEFAULT_PULL_LIMIT = 500;

    private final EmgRoomSeqService seqService;
    private final EmgRoomEventMapper eventMapper;
    private final EmgRoomLookup roomLookup;
    private final EmgRoomAccessGuard accessGuard;
    private final EmgRoomBroadcaster broadcaster;

    /**
     * 构造事件服务。
     *
     * @param seqService   序号分配器
     * @param eventMapper  事件 Mapper
     * @param roomLookup   房间读取原语
     * @param accessGuard  准入守卫
     * @param broadcaster  广播出口
     */
    public EmgRoomEventServiceImpl(EmgRoomSeqService seqService, EmgRoomEventMapper eventMapper,
                                   EmgRoomLookup roomLookup, EmgRoomAccessGuard accessGuard,
                                   EmgRoomBroadcaster broadcaster) {
        this.seqService = seqService;
        this.eventMapper = eventMapper;
        this.roomLookup = roomLookup;
        this.accessGuard = accessGuard;
        this.broadcaster = broadcaster;
    }

    /**
     * 追加一条房间事件。
     *
     * @param cmd 事件命令
     * @return 本次事件在房间内的序号
     * @throws EmgBizException 序号分配失败抛 6032
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public long append(EmgEventAppendCmd cmd) {
        return EmgDataSourceContext.runOnSlave(() -> doAppend(cmd));
    }

    /**
     * 追加事件的实际实现（在 slave 上下文内执行）。
     *
     * @param cmd 事件命令
     * @return 序号
     */
    private long doAppend(EmgEventAppendCmd cmd) {
        if (cmd == null || cmd.roomId() == null || cmd.roomNo() == null) {
            throw new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE, "事件参数不完整");
        }
        long seq = seqService.nextSeq(cmd.roomNo(), cmd.roomId());
        EmgPlotLog log = new EmgPlotLog();
        log.setRoomId(cmd.roomId());
        log.setPlotId(cmd.plotId());
        log.setSeqNo(seq);
        log.setOpType(cmd.opType() == null ? null : cmd.opType().name());
        log.setEventType(cmd.wsType() == null ? null : cmd.wsType().name());
        log.setOperatorId(cmd.operatorId());
        log.setOperatorName(cmd.operatorName());
        log.setBeforeSnapshot(cmd.beforeJson());
        log.setAfterSnapshot(cmd.afterJson());
        log.setTraceId(MDC.get("traceId"));
        eventMapper.insert(log);

        if (cmd.wsType() != null) {
            Map<String, Object> payload = cmd.payload() == null
                    ? new LinkedHashMap<>()
                    : new LinkedHashMap<>(cmd.payload());
            payload.putIfAbsent("logId", log.getLogId());
            payload.putIfAbsent("seq", seq);
            // 受众为空表示房间全员，走原重载（语义与 P2 完全一致）；
            // 受限图形（DEPT/CUSTOM）才走带受众的重载，把投递范围收窄到可见席位
            String from = cmd.operatorId() == null ? EmgWsEnvelope.FROM_SYSTEM : String.valueOf(cmd.operatorId());
            if (cmd.audience() == null) {
                broadcaster.broadcast(cmd.roomNo(), cmd.wsType(), seq, from, payload);
            } else {
                broadcaster.broadcast(cmd.roomNo(), cmd.wsType(), seq, from, payload, cmd.audience());
            }
        }
        return seq;
    }

    /**
     * 补拉指定序号之后的事件。
     *
     * @param roomNo   房间号
     * @param afterSeq 起始序号（不含）
     * @param limit    单次条数，可空
     * @param userId   当前用户
     * @return 补拉结果
     * @throws EmgBizException 房间不存在抛 6111；非成员抛 6007；已被移除抛 6009
     */
    @Override
    public EmgRoomEventPageVo pull(String roomNo, Long afterSeq, Integer limit, Long userId) {
        return EmgDataSourceContext.runOnSlave(() -> doPull(roomNo, afterSeq, limit, userId));
    }

    /**
     * 补拉的实际实现（在 slave 上下文内执行）。
     *
     * @param roomNo   房间号
     * @param afterSeq 起始序号
     * @param limit    单次条数
     * @param userId   当前用户
     * @return 补拉结果
     */
    private EmgRoomEventPageVo doPull(String roomNo, Long afterSeq, Integer limit, Long userId) {
        EmgRoom room = roomLookup.requireRoom(roomNo);
        EmgRoomMember member = roomLookup.findMember(room.getRoomId(), userId);
        accessGuard.requireReadable(room, member);

        long after = afterSeq == null ? 0L : Math.max(0L, afterSeq);
        int size = limit == null ? DEFAULT_PULL_LIMIT : Math.max(1, Math.min(limit, MAX_PULL_LIMIT));
        // 多取一条用于判断 hasMore，避免再发一次 count 查询
        List<EmgPlotLog> rows = eventMapper.selectAfterSeq(room.getRoomId(), after, size + 1);
        boolean hasMore = rows.size() > size;
        if (hasMore) {
            rows = new ArrayList<>(rows.subList(0, size));
        }
        List<EmgWsEnvelope> events = new ArrayList<>(rows.size());
        long nextAfterSeq = after;
        for (EmgPlotLog row : rows) {
            events.add(EmgEventEnvelopeMapper.toEnvelope(roomNo, row));
            nextAfterSeq = Math.max(nextAfterSeq, row.getSeqNo());
        }
        long maxSeq = seqService.currentMaxSeq(room.getRoomId());
        return new EmgRoomEventPageVo(List.copyOf(events), nextAfterSeq, maxSeq, hasMore);
    }


}