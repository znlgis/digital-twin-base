package com.ruoyi.emg.domain.vo;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 留痕列表行（API-E801 出参）。
 *
 * <p>不含前后快照：列表一页最多 200 行，每行都带 jsonb 快照会把响应放大一个数量级，
 * 而时间轴只展示「谁在什么时候做了什么」。需要快照时走 E803 单条详情，
 * 这也是 §6.9 把 E801 与 E803 拆成两个接口的原因。</p>
 *
 * @param logId        留痕主键
 * @param plotId       图形 UUID，房间级事件为空
 * @param seqNo        房间内序号
 * @param opType       操作类型（11 类）
 * @param eventType    实时消息类型（17 类），可空
 * @param operatorId   操作人用户 ID
 * @param operatorName 操作人姓名快照
 * @param opTime       操作时间
 * @param traceId      链路标识，可空
 *
 * @author 项目实施组
 */
public record EmgPlotLogRowVo(Long logId, UUID plotId, Long seqNo, String opType, String eventType,
                              Long operatorId, String operatorName, OffsetDateTime opTime, String traceId) {
}
