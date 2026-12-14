package com.ruoyi.emg.collab.ws;

import com.ruoyi.emg.collab.EmgRoomBroadcaster;
import com.ruoyi.emg.domain.enums.EmgWsMessageType;
import com.ruoyi.emg.domain.vo.EmgWsEnvelope;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/**
 * 基于进程内 WebSocket 会话表的广播器实现。
 *
 * <p>依据：详设 V1.0 §3.3/§3.5 与 §3.7。广播失败不回滚业务数据：本类任何分支都不抛异常，
 * 只返回 false 并打日志，补拉接口兜底（§3.3「广播失败不回滚业务数据，由补拉机制兜底」）。</p>
 *
 * <p><b>为什么时间戳在这里生成</b>：信封的 ts 表示「该消息进入房间事件流的时刻」，
 * 与序号同在服务端生成，客户端不能用本地时间冒充；若由调用方传，多个入口各取一次时间，
 * 同一次操作的两条消息会拿到不同时刻，回放时序看起来像是抖动。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgWsBroadcaster implements EmgRoomBroadcaster {

    private final EmgWsSessionRegistry sessionRegistry;

    /**
     * 构造广播器。
     *
     * @param sessionRegistry 会话注册表
     */
    public EmgWsBroadcaster(EmgWsSessionRegistry sessionRegistry) {
        this.sessionRegistry = sessionRegistry;
    }

    /**
     * 向房间广播。
     *
     * @param roomNo  房间号
     * @param type    消息类型
     * @param seq     序号
     * @param from    来源
     * @param payload 载荷
     * @return 至少送达一个席位返回 true
     */
    @Override
    public boolean broadcast(String roomNo, EmgWsMessageType type, long seq, String from,
                             Map<String, Object> payload) {
        return broadcast(roomNo, type, seq, from, payload, null);
    }

    /**
     * 向指定受众广播。
     *
     * <p>受众为 null 走房间广播；空集直接返回 false（没人能看，连序列化都省掉）。
     * 两个分支共用同一次时间戳与同一个序号，保证「同一条消息在全部席位上 seq 一致」，
     * 否则受限图形的消息在补拉里对不上实时流。</p>
     *
     * @param roomNo          房间号
     * @param type            消息类型
     * @param seq             序号
     * @param from            来源
     * @param payload         载荷
     * @param audienceUserIds 受众，null 表示全员
     * @return 至少送达一个席位返回 true
     */
    @Override
    public boolean broadcast(String roomNo, EmgWsMessageType type, long seq, String from,
                             Map<String, Object> payload, Set<Long> audienceUserIds) {
        if (roomNo == null || type == null) {
            return false;
        }
        if (audienceUserIds != null && audienceUserIds.isEmpty()) {
            return false;
        }
        EmgWsEnvelope envelope = EmgWsEnvelope.server(type, seq, System.currentTimeMillis(), roomNo, payload);
        if (audienceUserIds == null) {
            return sessionRegistry.sendToRoom(roomNo, envelope);
        }
        return sessionRegistry.sendToUsers(roomNo, envelope, audienceUserIds);
    }
}