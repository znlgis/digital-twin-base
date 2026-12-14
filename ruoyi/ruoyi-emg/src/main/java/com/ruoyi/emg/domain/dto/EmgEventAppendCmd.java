package com.ruoyi.emg.domain.dto;

import com.ruoyi.emg.domain.enums.EmgPlotOpType;
import com.ruoyi.emg.domain.enums.EmgWsMessageType;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 追加房间事件的命令对象。
 *
 * <p>为什么用命令对象而不是十几个参数：房间事件是「留痕 + 序号 + 广播」的三合一动作，
 * 参数一旦散开，P3 标绘域接进来时每个调用点都要重复记忆参数顺序；
 * 命令对象把「写什么事件」与「怎么发」绑在一起，也便于后续加字段（traceId、来源客户端）。</p>
 *
 * <p><b>beforeJson / afterJson 是已序列化的 JSON 字符串</b>：留痕表列类型是 jsonb，
 * 由 service 组装快照并序列化后写入；事件服务不解析快照内容，避免在日志域里
 * 出现「知道图形字段」的隐性耦合。</p>
 *
 * @param roomId       房间 ID
 * @param roomNo       房间号
 * @param plotId       图形 ID，房间级事件为空
 * @param opType       留痕操作类型
 * @param operatorId   操作人用户 ID
 * @param operatorName 操作人姓名
 * @param beforeJson   变更前快照 JSON，可空
 * @param afterJson    变更后快照 JSON，可空
 * @param wsType       对应的实时消息类型；为空表示只留痕不广播
 * @param payload      广播载荷，可为空
 * @param audience     广播受众（可见用户 ID）；null 表示房间全员。图形级权限（DEPT/CUSTOM）
 *                     产生的领域消息用它把投递范围收窄到有权查看的席位，避免受限图形的
 *                     几何随房间广播泄漏给越权席位（ACB-08）
 *
 * @author 项目实施组
 */
public record EmgEventAppendCmd(Long roomId, String roomNo, UUID plotId, EmgPlotOpType opType,
                                Long operatorId, String operatorName, String beforeJson, String afterJson,
                                EmgWsMessageType wsType, Map<String, Object> payload, Set<Long> audience) {

    /**
     * 兼容构造：不指定受众，按房间全员广播。
     *
     * <p>保留这个重载是为了让 P2 的成员/房间事件调用点与既有单测零改动：
     * 那些事件没有图形级权限语义，受众恒为全员。</p>
     *
     * @param roomId       房间 ID
     * @param roomNo       房间号
     * @param plotId       图形 ID，房间级事件为空
     * @param opType       留痕操作类型
     * @param operatorId   操作人用户 ID
     * @param operatorName 操作人姓名
     * @param beforeJson   变更前快照，可空
     * @param afterJson    变更后快照，可空
     * @param wsType       实时消息类型，为空表示只留痕不广播
     * @param payload      广播载荷，可为空
     */
    public EmgEventAppendCmd(Long roomId, String roomNo, UUID plotId, EmgPlotOpType opType,
                             Long operatorId, String operatorName, String beforeJson, String afterJson,
                             EmgWsMessageType wsType, Map<String, Object> payload) {
        this(roomId, roomNo, plotId, opType, operatorId, operatorName, beforeJson, afterJson, wsType, payload, null);
    }
}