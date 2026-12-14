package com.ruoyi.emg.collab.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgPresenceRegistry;
import com.ruoyi.emg.domain.vo.EmgWsEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * 房间 WebSocket 会话注册表：登记连接、发送、关闭。
 *
 * <p>依据：详设 V1.0 §3.3 表 3-3「单连接上限 单房间 50 条；超限拒绝新连接」与
 * §3.7「广播线程池按房间分片，每片单线程串行发送以保证序号顺序」。</p>
 *
 * <h3>为什么每个房间一把锁而不是全局锁</h3>
 * 广播要保证同一房间内「序号递增与发送顺序一致」：若两个线程并发向同一会话写入，
 * 底层 WebSocket 会抛「TEXT_PARTIAL_WRITING」，且客户端可能先收到 seq=5 再收到 seq=4。
 * 按房间粒度串行即可满足协议要求，同时不阻塞其它房间——
 * 全局锁在 50 个房间同时广播时会成为明显的排队点。</p>
 *
 * <h3>为什么发送失败要移除会话</h3>
 * 连接已断但尚未触发 afterConnectionClosed（TCP 半开）时，继续保留会话会让每一轮广播
 * 都产生一次异常与一条日志；移除后由补拉机制兜底，符合「广播失败不回滚业务数据」的口径。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgWsSessionRegistry {

    private static final Logger log = LoggerFactory.getLogger(EmgWsSessionRegistry.class);

    private final ObjectMapper objectMapper;
    private final EmgPresenceRegistry presenceRegistry;

    /** roomNo -> 会话集合 */
    private final Map<String, CopyOnWriteArraySet<WebSocketSession>> sessions = new ConcurrentHashMap<>();

    /** roomNo -> 发送锁 */
    private final Map<String, Object> locks = new ConcurrentHashMap<>();

    /**
     * 构造注册表。
     *
     * @param objectMapper       JSON 序列化器（Spring Boot 自动配置，全局唯一，避免各模块自建）
     * @param presenceRegistry   在线席位注册表
     */
    public EmgWsSessionRegistry(ObjectMapper objectMapper, EmgPresenceRegistry presenceRegistry) {
        this.objectMapper = objectMapper;
        this.presenceRegistry = presenceRegistry;
    }

    /**
     * 登记新连接。
     *
     * @param session WebSocket 会话
     * @param roomNo  房间号
     * @param userId  用户 ID
     * @return 登记成功返回 true；房间连接数已达上限返回 false（调用方应拒绝该连接）
     */
    public boolean register(WebSocketSession session, String roomNo, Long userId) {
        CopyOnWriteArraySet<WebSocketSession> roomSessions =
                sessions.computeIfAbsent(roomNo, k -> new CopyOnWriteArraySet<>());
        synchronized (lockOf(roomNo)) {
            if (roomSessions.size() >= EmgPresenceRegistry.MAX_SESSIONS_PER_ROOM) {
                log.warn("房间连接数已达上限，拒绝新连接：roomNo={}, limit={}",
                        roomNo, EmgPresenceRegistry.MAX_SESSIONS_PER_ROOM);
                return false;
            }
            roomSessions.add(session);
        }
        presenceRegistry.online(roomNo, userId);
        return true;
    }

    /**
     * 注销连接。
     *
     * <p>同一用户可能有多端连接（多席位），只有该用户最后一端断开时才标记离线：
     * 直接 offline 会让「手机端还在看」的用户在成员面板上突然变成离线。</p>
     *
     * @param session WebSocket 会话
     * @param roomNo  房间号
     * @param userId  用户 ID
     */
    public void unregister(WebSocketSession session, String roomNo, Long userId) {
        CopyOnWriteArraySet<WebSocketSession> roomSessions = sessions.get(roomNo);
        if (roomSessions != null) {
            synchronized (lockOf(roomNo)) {
                roomSessions.remove(session);
                if (roomSessions.isEmpty()) {
                    sessions.remove(roomNo);
                }
            }
        }
        boolean stillOnline = roomSessions != null && roomSessions.stream()
                .anyMatch(s -> userId != null && userId.equals(s.getAttributes().get(EmgWsAttributes.USER_ID)));
        if (!stillOnline) {
            presenceRegistry.offline(roomNo, userId);
        }
    }

    /**
     * 向房间内全部席位发送信封。
     *
     * @param roomNo   房间号
     * @param envelope 信封
     * @return 至少成功送达一个席位返回 true
     */
    public boolean sendToRoom(String roomNo, EmgWsEnvelope envelope) {
        CopyOnWriteArraySet<WebSocketSession> roomSessions = sessions.get(roomNo);
        if (roomSessions == null || roomSessions.isEmpty()) {
            return false;
        }
        String text;
        try {
            text = objectMapper.writeValueAsString(envelope);
        } catch (IOException e) {
            log.error("消息序列化失败：roomNo={}, type={}", roomNo, envelope.getType(), e);
            return false;
        }
        boolean anySent = false;
        synchronized (lockOf(roomNo)) {
            for (WebSocketSession session : roomSessions) {
                if (sendText(session, text)) {
                    anySent = true;
                } else {
                    roomSessions.remove(session);
                }
            }
        }
        return anySent;
    }

    /**
     * 向房间内指定用户集合发送信封（图形级权限受限消息使用）。
     *
     * <p>为什么复用房间锁：受限消息与房间广播可能同时到达同一会话，
     * 底层 WebSocket 不允许并发写；用同一把房间锁串行化后，同一房间内的消息顺序
     * 仍由 seq 单调保证。过滤按会话属性里的 userId 进行，而不是依赖传入的集合
     * 与在线会话完全一致——离线用户不在会话表里，天然跳过。</p>
     *
     * @param roomNo    房间号
     * @param envelope  信封
     * @param userIds   允许接收的用户 ID 集合；空集直接返回 false
     * @return 至少成功送达一个席位返回 true
     */
    public boolean sendToUsers(String roomNo, EmgWsEnvelope envelope, Set<Long> userIds) {
        CopyOnWriteArraySet<WebSocketSession> roomSessions = sessions.get(roomNo);
        if (roomSessions == null || roomSessions.isEmpty() || userIds == null || userIds.isEmpty()) {
            return false;
        }
        String text;
        try {
            text = objectMapper.writeValueAsString(envelope);
        } catch (IOException e) {
            log.error("受限消息序列化失败：roomNo={}, type={}", roomNo, envelope.getType(), e);
            return false;
        }
        boolean anySent = false;
        synchronized (lockOf(roomNo)) {
            for (WebSocketSession session : roomSessions) {
                Object userId = session.getAttributes().get(EmgWsAttributes.USER_ID);
                if (!(userId instanceof Long id) || !userIds.contains(id)) {
                    continue;
                }
                if (sendText(session, text)) {
                    anySent = true;
                } else {
                    roomSessions.remove(session);
                }
            }
        }
        return anySent;
    }

    /**
     * 向单个会话发送信封。
     *
     * @param session  会话
     * @param envelope 信封
     * @return 发送成功返回 true
     */
    public boolean sendToSession(WebSocketSession session, EmgWsEnvelope envelope) {
        try {
            return sendText(session, objectMapper.writeValueAsString(envelope));
        } catch (IOException e) {
            log.error("单播序列化失败：type={}", envelope.getType(), e);
            return false;
        }
    }

    /**
     * 关闭房间内全部连接（房间关闭时调用）。
     *
     * @param roomNo 房间号
     * @param reason 关闭原因，会作为关闭帧描述发给客户端
     */
    public void closeRoom(String roomNo, String reason) {
        CopyOnWriteArraySet<WebSocketSession> roomSessions = sessions.remove(roomNo);
        if (roomSessions == null) {
            return;
        }
        for (WebSocketSession session : roomSessions) {
            try {
                if (session.isOpen()) {
                    session.close(new CloseStatus(4000, reason == null ? "room closed" : reason));
                }
            } catch (IOException e) {
                log.debug("关闭会话失败：roomNo={}, sessionId={}", roomNo, session.getId());
            }
        }
        presenceRegistry.clear(roomNo);
    }

    /**
     * 关闭指定用户在该房间的全部连接（踢出/移除时调用）。
     *
     * @param roomNo 房间号
     * @param userId 用户 ID
     * @param reason 关闭原因
     */
    public void closeUser(String roomNo, Long userId, String reason) {
        CopyOnWriteArraySet<WebSocketSession> roomSessions = sessions.get(roomNo);
        if (roomSessions == null) {
            return;
        }
        synchronized (lockOf(roomNo)) {
            List<WebSocketSession> targets = new ArrayList<>();
            for (WebSocketSession session : roomSessions) {
                if (userId != null && userId.equals(session.getAttributes().get(EmgWsAttributes.USER_ID))) {
                    targets.add(session);
                }
            }
            for (WebSocketSession session : targets) {
                roomSessions.remove(session);
                try {
                    if (session.isOpen()) {
                        session.close(new CloseStatus(4001, reason == null ? "removed" : reason));
                    }
                } catch (IOException e) {
                    log.debug("关闭会话失败：roomNo={}, userId={}", roomNo, userId);
                }
            }
        }
        presenceRegistry.offline(roomNo, userId);
    }

    /**
     * 房间当前连接数（测试与监控用）。
     *
     * @param roomNo 房间号
     * @return 连接数
     */
    public int sessionCount(String roomNo) {
        CopyOnWriteArraySet<WebSocketSession> roomSessions = sessions.get(roomNo);
        return roomSessions == null ? 0 : roomSessions.size();
    }

    /**
     * 取房间发送锁。
     *
     * @param roomNo 房间号
     * @return 该房间的锁对象
     */
    private Object lockOf(String roomNo) {
        return locks.computeIfAbsent(roomNo, k -> new Object());
    }

    /**
     * 实际发送文本帧。
     *
     * @param session 会话
     * @param text    文本
     * @return 成功返回 true
     */
    private boolean sendText(WebSocketSession session, String text) {
        if (session == null || !session.isOpen()) {
            return false;
        }
        try {
            synchronized (session) {
                session.sendMessage(new TextMessage(text));
            }
            return true;
        } catch (IOException | IllegalStateException e) {
            log.debug("发送失败，移除会话：sessionId={}, cause={}", session.getId(), e.getMessage());
            return false;
        }
    }

    /**
     * 会话属性键常量。
     *
     * <p>握手拦截器写入、处理器读取，用常量避免两边字符串写错导致 userId 为空。</p>
     *
     * @author 项目实施组
     */
    public static final class EmgWsAttributes {

        /** 房间号 */
        public static final String ROOM_NO = "emg.roomNo";

        /** 用户 ID */
        public static final String USER_ID = "emg.userId";

        /** 用户姓名 */
        public static final String USER_NAME = "emg.userName";

        /** 客户端标识 */
        public static final String CLIENT_ID = "emg.clientId";

        /** 客户端声明的 lastSeq */
        public static final String LAST_SEQ = "emg.lastSeq";

        private EmgWsAttributes() {
        }
    }
}