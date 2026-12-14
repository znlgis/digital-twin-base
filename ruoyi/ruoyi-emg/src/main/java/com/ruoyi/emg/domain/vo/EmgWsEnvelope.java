package com.ruoyi.emg.domain.vo;

import com.ruoyi.emg.domain.enums.EmgWsMessageType;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 实时通道统一信封（v/type/seq/ts/roomNo/from/payload）。
 *
 * <p>依据：详设 V1.0 §6.10 与 §3.3 代码 3-2。补拉接口与实时流共用本结构，
 * 客户端无需区分来源（§6.10 末段），因此它必须是纯数据对象，不带任何「从哪来」的标记。</p>
 *
 * <h3>为什么 seq 用 long 且允许 0</h3>
 * 0 表示「尚无序号」——客户端首次握手、房间还没有任何事件时会出现。
 * 若用包装类型 null 表达，前端要做空判断；用基本类型 + 0 哨兵更省事，
 * 且序号本身从 1 开始（{@code nextSeq} 首次为 1），0 永远不会被真实事件占用。</p>
 *
 * <h3>为什么 payload 是 LinkedHashMap</h3>
 * 回放与实时消息要能被人工比对（联调时直接看抓包），保持插入顺序让同一事件的
 * 两次序列化结果一致；HashMap 的顺序随 JDK 实现变化，会让「同一条消息两次收到却不同」
 * 这种误判浪费大量时间。</p>
 *
 * <p>本类不可变：构造时对 payload 做防御性拷贝并禁止外部修改，
 * 避免广播线程发送到一半被业务线程改掉字段。</p>
 *
 * @author 项目实施组
 */
public final class EmgWsEnvelope {

    /** 信封版本，当前固定 1（§14.4：新增消息类型不升版本，删除类型才跨两版） */
    public static final int VERSION = 1;

    /** 服务端来源标识 */
    public static final String FROM_SYSTEM = "system";

    private final int v;
    private final String type;
    private final long seq;
    private final long ts;
    private final String roomNo;
    private final String from;
    private final Map<String, Object> payload;

    /**
     * 全参构造。
     *
     * @param v      信封版本
     * @param type   消息类型名
     * @param seq    房间内单调递增序号，0 表示无
     * @param ts     时间戳毫秒
     * @param roomNo 房间号
     * @param from   来源（服务端为 system，客户端为用户 ID 字符串）
     * @param payload 载荷，可为空
     * @throws IllegalArgumentException type 为空时抛出
     */
    public EmgWsEnvelope(int v, String type, long seq, long ts, String roomNo, String from,
                         Map<String, Object> payload) {
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("type 不能为空");
        }
        this.v = v;
        this.type = type;
        this.seq = seq;
        this.ts = ts;
        this.roomNo = roomNo;
        this.from = from;
        this.payload = payload == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(payload));
    }

    /**
     * 构造服务端消息。
     *
     * @param type    消息类型
     * @param seq     序号
     * @param ts      时间戳毫秒
     * @param roomNo  房间号
     * @param payload 载荷
     * @return 信封
     */
    public static EmgWsEnvelope server(EmgWsMessageType type, long seq, long ts, String roomNo,
                                       Map<String, Object> payload) {
        return new EmgWsEnvelope(VERSION, type.name(), seq, ts, roomNo, FROM_SYSTEM, payload);
    }

    /**
     * 构造客户端消息（测试与回放校验用）。
     *
     * @param type    消息类型
     * @param seq     序号
     * @param ts      时间戳毫秒
     * @param roomNo  房间号
     * @param from    来源标识
     * @param payload 载荷
     * @return 信封
     */
    public static EmgWsEnvelope client(EmgWsMessageType type, long seq, long ts, String roomNo,
                                       String from, Map<String, Object> payload) {
        return new EmgWsEnvelope(VERSION, type.name(), seq, ts, roomNo, from, payload);
    }

    public int getV() { return v; }
    public String getType() { return type; }
    public long getSeq() { return seq; }
    public long getTs() { return ts; }
    public String getRoomNo() { return roomNo; }
    public String getFrom() { return from; }
    public Map<String, Object> getPayload() { return payload; }
}
