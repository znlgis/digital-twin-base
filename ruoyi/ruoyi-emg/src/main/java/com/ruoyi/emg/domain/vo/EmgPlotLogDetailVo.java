package com.ruoyi.emg.domain.vo;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 留痕单条详情（API-E803 出参）。
 *
 * <p>前后快照以 JSON 原样返回：F7-03 要求「选择两条记录比较，展示差异字段」，
 * 差异计算必须基于原始字段集合，服务端先做一遍 diff 只会丢掉前端需要的上下文
 * （例如几何数组里具体哪个节点变了）。</p>
 *
 * @param logId        留痕主键
 * @param roomNo       房间号
 * @param plotId       图形 UUID，可空
 * @param seqNo        序号
 * @param opType       操作类型
 * @param eventType    实时消息类型，可空
 * @param operatorId   操作人用户 ID
 * @param operatorName 操作人姓名
 * @param opTime       操作时间
 * @param before       变更前快照，可空
 * @param after        变更后快照，可空
 * @param traceId      链路标识，可空
 *
 * @author 项目实施组
 */
public record EmgPlotLogDetailVo(Long logId, String roomNo, UUID plotId, Long seqNo, String opType,
                                 String eventType, Long operatorId, String operatorName, OffsetDateTime opTime,
                                 JsonNode before, JsonNode after, String traceId) {
}
