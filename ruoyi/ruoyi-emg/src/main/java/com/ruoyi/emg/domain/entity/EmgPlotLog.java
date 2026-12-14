package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 标绘留痕表实体（emg_plot_log）。
 *
 * <p>依据：V1.0 §5.5 代码 5-3。B0 用它承载「房间级事件流」：补拉接口按 (room_id, seq_no)
 * 区间顺序读出，转成 WebSocket 信封回放；P3 标绘域直接复用同一张表与同一套序号，
 * 保证回放顺序与现场一致（§5.5 正文）。</p>
 *
 * <p><b>plot_id 为什么允许为空</b>：成员权限变更、房间开关这类事件不属于任何图形，
 * 但同样要进留痕与回放；用可空列表达「房间级事件」，比另建一张事件表更简单，
 * 代价是查询时必须显式处理 NULL（见 {@code uk_emg_plot_log_seq} 与回放 SQL）。</p>
 *
 * @author 项目实施组
 */
public class EmgPlotLog {

    /** 留痕主键 */
    private Long logId;
    /** 房间 ID */
    private Long roomId;
    /** 图形 ID，房间级事件为空 */
    private UUID plotId;
    /** 房间内单调递增序号 */
    private Long seqNo;
    /** 操作类型，取 {@code EmgPlotOpType} 名称 */
    private String opType;
    /** 实时消息类型，取 {@code EmgWsMessageType} 名称；补拉按本列还原信封 type */
    private String eventType;
    /** 操作人用户 ID */
    private Long operatorId;
    /** 操作人姓名快照 */
    private String operatorName;
    /** 操作时间 */
    private OffsetDateTime opTime;
    /** 变更前快照 JSON */
    private String beforeSnapshot;
    /** 变更后快照 JSON */
    private String afterSnapshot;
    /** 链路标识 */
    private String traceId;

    public Long getLogId() { return logId; }
    public void setLogId(Long logId) { this.logId = logId; }
    public Long getRoomId() { return roomId; }
    public void setRoomId(Long roomId) { this.roomId = roomId; }
    public UUID getPlotId() { return plotId; }
    public void setPlotId(UUID plotId) { this.plotId = plotId; }
    public Long getSeqNo() { return seqNo; }
    public void setSeqNo(Long seqNo) { this.seqNo = seqNo; }
    public String getOpType() { return opType; }
    public void setOpType(String opType) { this.opType = opType; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    public Long getOperatorId() { return operatorId; }
    public void setOperatorId(Long operatorId) { this.operatorId = operatorId; }
    public String getOperatorName() { return operatorName; }
    public void setOperatorName(String operatorName) { this.operatorName = operatorName; }
    public OffsetDateTime getOpTime() { return opTime; }
    public void setOpTime(OffsetDateTime opTime) { this.opTime = opTime; }
    public String getBeforeSnapshot() { return beforeSnapshot; }
    public void setBeforeSnapshot(String beforeSnapshot) { this.beforeSnapshot = beforeSnapshot; }
    public String getAfterSnapshot() { return afterSnapshot; }
    public void setAfterSnapshot(String afterSnapshot) { this.afterSnapshot = afterSnapshot; }
    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }
}
