package com.ruoyi.emg.collab;

import com.ruoyi.emg.domain.enums.EmgEventType;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.mapper.EmgRoomMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/**
 * 房间号生成器：事件类型编码 + 8 位日期 + 4 位序列。
 *
 * <p>依据：B0 任务书的房间号规则；详设 §5.3 只给了「前缀加日期加随机串」的形态，
 * 并用 {@code EMG20260113A7K3} 举例。任务书把后 4 位从随机串改为序列，
 * 原因是一线排障时随机串无法表达「今天第几个房间」，而序列号可以直接看出量级与先后；
 * 代价是多实例并发时可能出现一次唯一冲突，用「重试 + 唯一约束兜底」处理（见 {@link #generate}）。</p>
 *
 * <h3>为什么序列从数据库取而不是 Redis INCR</h3>
 * 房间号要在落库失败时能够丢弃而不留空洞，用库内最大值 +1 最直接；
 * Redis 计数无法在事务回滚时回退，会留下不可解释的跳号。房间创建是低频写操作
 * （§6.11 每用户 20 次每分钟），一次 max 查询的成本可以接受。</p>
 *
 * <h3>并发安全的边界</h3>
 * 两个请求同时算出同一个号时，后插入者会撞 uk_emg_room_no；调用方捕获唯一冲突后
 * 重新生成即可。这里是「尽力而为 + 数据库兜底」，不引入分布式锁——
 * 为一次低频创建引入锁，得不偿失。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgRoomNoGenerator {

    private static final Logger log = LoggerFactory.getLogger(EmgRoomNoGenerator.class);

    /** 日期段格式：8 位 */
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");

    /** 序列位数 */
    private static final int SEQ_WIDTH = 4;

    /** 单日单类型最大房间数 */
    private static final int MAX_SEQ = 9999;

    private final EmgRoomMapper roomMapper;
    private final Clock clock;

    /**
     * Spring 装配用构造：使用系统默认时区时钟。
     *
     * <p>日期段必须是「运营日」而非 UTC 日：应急指挥按本地时间理解「今天」，
     * 用 UTC 会让晚上 8 点之后建的房间落到第二天，排障时对不上。</p>
     *
     * <p><b>为什么必须标 @Autowired</b>：本类有两个构造器且没有无参构造器。
     * Spring 在"多构造器且都没有注解"时只认无参构造器，找不到就抛
     * {@code NoSuchMethodException: EmgRoomNoGenerator.<init>()}，整座应用起不来。
     * 这个错在单测里看不见——测试直接 new，根本不经过容器。</p>
     *
     * @param roomMapper 房间 Mapper
     */
    @Autowired
    public EmgRoomNoGenerator(EmgRoomMapper roomMapper) {
        this(roomMapper, Clock.systemDefaultZone());
    }

    /**
     * 测试用构造。
     *
     * @param roomMapper 房间 Mapper
     * @param clock      时钟
     */
    public EmgRoomNoGenerator(EmgRoomMapper roomMapper, Clock clock) {
        if (roomMapper == null) {
            throw new IllegalArgumentException("roomMapper 不能为空");
        }
        this.roomMapper = roomMapper;
        this.clock = clock == null ? Clock.systemDefaultZone() : clock;
    }

    /**
     * 生成房间号。
     *
     * @param eventType 事件类型编码或中文标签
     * @return 房间号，形如 {@code FIRE202601130001}
     * @throws EmgBizException 事件类型非法抛 6101；当日序列耗尽抛 6108
     */
    public String generate(String eventType) {
        String code = EmgEventType.normalizeCode(eventType)
                .orElseThrow(() -> new EmgBizException(EmgErrorCode.TRANSPORT_PARAM_INVALID,
                        "事件类型不合法：" + eventType));
        String prefix = code + LocalDate.now(clock).format(DATE_FORMAT);
        int next = nextSequence(prefix);
        String roomNo = prefix + String.format("%0" + SEQ_WIDTH + "d", next);
        if (roomNo.length() > 32) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FIELD_OUT_OF_RANGE, "房间号超出长度上限");
        }
        return roomNo;
    }

    /**
     * 解析房间号中的日期段，供管理端按日期筛选。
     *
     * @param roomNo 房间号
     * @return 日期；格式不符返回 {@link Optional#empty()}
     */
    public static Optional<LocalDate> parseDate(String roomNo) {
        if (roomNo == null || roomNo.length() < 12) {
            return Optional.empty();
        }
        String datePart = roomNo.substring(roomNo.length() - 12, roomNo.length() - 4);
        try {
            return Optional.of(LocalDate.parse(datePart, DATE_FORMAT));
        } catch (java.time.format.DateTimeParseException e) {
            return Optional.empty();
        }
    }

    /**
     * 计算下一个序列号。
     *
     * @param prefix 房间号前缀（编码 + 日期）
     * @return 序列号，从 1 开始
     * @throws EmgBizException 单日序列耗尽抛 6108
     */
    private int nextSequence(String prefix) {
        String maxRoomNo = EmgDataSourceContext.runOnSlave(() -> roomMapper.selectMaxRoomNoByPrefix(prefix));
        int next = 1;
        if (maxRoomNo != null && maxRoomNo.length() > prefix.length()) {
            String seqPart = maxRoomNo.substring(prefix.length());
            try {
                next = Integer.parseInt(seqPart) + 1;
            } catch (NumberFormatException e) {
                // 历史数据或人工插入的号不是纯数字：忽略，从 1 重试并让唯一约束兜底
                log.warn("房间号序列段不是数字，按 1 重新开始：roomNo={}", maxRoomNo);
            }
        }
        if (next > MAX_SEQ) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FIELD_OUT_OF_RANGE,
                    "当日房间数量已达上限 " + MAX_SEQ + "，请更换事件类型或联系运维");
        }
        return next;
    }
}