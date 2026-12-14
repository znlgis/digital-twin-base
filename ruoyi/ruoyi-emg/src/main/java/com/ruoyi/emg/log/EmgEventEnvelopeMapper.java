package com.ruoyi.emg.log;

import com.ruoyi.emg.domain.entity.EmgPlotLog;
import com.ruoyi.emg.domain.enums.EmgWsMessageType;
import com.ruoyi.emg.domain.vo.EmgWsEnvelope;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 留痕行 → 实时信封的统一转换。
 *
 * <p>依据：详设 V1.0 §6.10 末段「补拉结果与实时流共用同一信封结构，客户端无需区分来源」。
 * 转换规则只有一处实现，补拉（E108 的房间事件）与回放（E802/E804）都调用它：
 * 若两处各写一份，某一处加了字段而另一处没加，客户端从「实时」切到「回放」时会发现
 * 同一事件的载荷形状变了——这类漂移在联调期非常难被注意到。</p>
 *
 * <p>type 的取值顺序：先取留痕的 event_type（写留痕时已确定，与实时广播一致），
 * 再按 op_type 回退映射（P2 之前的历史数据没有 event_type），最后退回 LOG_APPEND
 * （无法归类的事件仍要能在时间轴上出现，而不是被丢弃）。</p>
 *
 * @author 项目实施组
 */
public final class EmgEventEnvelopeMapper {

    private EmgEventEnvelopeMapper() {
    }

    /**
     * 留痕行转信封。
     *
     * @param roomNo 房间号
     * @param row    留痕行
     * @return 与实时流结构一致的信封
     */
    public static EmgWsEnvelope toEnvelope(String roomNo, EmgPlotLog row) {
        EmgWsMessageType type = EmgWsMessageType.from(row.getEventType())
                .or(() -> EmgWsMessageType.fromOpType(row.getOpType()))
                .orElse(EmgWsMessageType.LOG_APPEND);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("logId", row.getLogId());
        payload.put("plotId", row.getPlotId() == null ? null : row.getPlotId().toString());
        payload.put("opType", row.getOpType());
        payload.put("operatorId", row.getOperatorId());
        payload.put("operatorName", row.getOperatorName());
        payload.put("opTime", row.getOpTime() == null ? null : row.getOpTime().toString());
        if (row.getAfterSnapshot() != null) {
            payload.put("after", row.getAfterSnapshot());
        }
        long ts = row.getOpTime() == null ? 0L : row.getOpTime().toInstant().toEpochMilli();
        return new EmgWsEnvelope(EmgWsEnvelope.VERSION, type.name(), row.getSeqNo(), ts, roomNo,
                EmgWsEnvelope.FROM_SYSTEM, payload);
    }
}
