package com.ruoyi.emg.collab.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.enums.DataSourceType;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgPresenceRegistry;
import com.ruoyi.emg.domain.dto.EmgPlotLockDto;
import com.ruoyi.emg.domain.dto.EmgPlotVisibleDto;
import com.ruoyi.emg.domain.enums.EmgWsMessageType;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgWsEnvelope;
import com.ruoyi.emg.plot.EmgPlotService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 房间实时通道处理器。
 *
 * <p>依据：详设 V1.0 §3.3 与 §6.10 表 6-18。连接建立后立即下发 ROOM_STATE；
 * 客户端上行只接受「方向允许」的类型（见 {@link EmgWsMessageType#allowsFromClient()}），
 * 其它类型一律忽略并计一次协议错误，不断开连接（§14.4 通用规则之一）。</p>
 *
 * <h3>为什么上行消息不分配序号</h3>
 * PING/PONG 是心跳，CURSOR 是瞬时感知；它们不写留痕，若也占用房间序号，
 * 补拉按 seq 区间扫描时会出现「序号连续但事件缺失」，客户端会误判为必须补拉而反复请求。
 * 因此这两类上行消息的 seq 固定为 0，客户端按类型判断不参与去重
 * （§7.3 的序号规则只覆盖持久事件）。</p>
 *
 * <h3>P3：PLOT_VISIBLE / PLOT_LOCK 不再是透传</h3>
 * B0 把这两类消息原样转发（注释写着「P3 接管后替换成落留痕 + 广播」）。P3 按 §6.10 表 6-18
 * 「双向」的语义接管：上行消息交给 {@link EmgPlotService}，由它判权、写 HIDE/SHOW 或
 * LOCK/UNLOCK 留痕、经 append 分配与留痕同源的 seq 并广播。这样客户端无论从 HTTP 还是
 * 实时通道发起操作，产生的留痕、序号与广播完全一致；若继续透传，实时通道会成为
 * 一条绕过判权与留痕的旁路。</p>
 *
 * <h3>为什么单房间连接上限在注册表里判</h3>
 * 上限是「单房间 50 条」（表 3-3），属于注册表的职责；处理器只处理注册失败的结果：
 * 发一条错误提示后按 policy violation 关闭。</p>
 *
 * <p><b>数据源</b>：WebSocket 回调不经过 Controller，因此本类在入口层声明 slave，
 * 让快照与成员查询落在业务库；理由见 {@code EmgRoomServiceImpl} 的类注释。</p>
 *
 * @author 项目实施组
 */
@Component
@DataSource(DataSourceType.SLAVE)
public class EmgRoomWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(EmgRoomWebSocketHandler.class);

    /** 协议错误计数（监控用） */
    private final AtomicLong protocolErrors = new AtomicLong();

    private final EmgWsSessionRegistry sessionRegistry;
    private final EmgPresenceRegistry presenceRegistry;
    private final EmgRoomStateProvider stateProvider;
    private final EmgPlotService plotService;
    private final ObjectMapper objectMapper;

    /**
     * 构造处理器。
     *
     * @param sessionRegistry  会话注册表
     * @param presenceRegistry 在线注册表
     * @param stateProvider    房间状态提供者
     * @param plotService      标绘服务（显隐/锁定上行消息的落地）
     * @param objectMapper     JSON 序列化器
     */
    public EmgRoomWebSocketHandler(EmgWsSessionRegistry sessionRegistry, EmgPresenceRegistry presenceRegistry,
                                   EmgRoomStateProvider stateProvider, EmgPlotService plotService,
                                   ObjectMapper objectMapper) {
        this.sessionRegistry = sessionRegistry;
        this.presenceRegistry = presenceRegistry;
        this.stateProvider = stateProvider;
        this.plotService = plotService;
        this.objectMapper = objectMapper;
    }

    /**
     * 连接建立：登记会话并下发 ROOM_STATE。
     *
     * @param session 会话
     */
    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        Object roomNoAttr = session.getAttributes().get(EmgWsSessionRegistry.EmgWsAttributes.ROOM_NO);
        Object userIdAttr = session.getAttributes().get(EmgWsSessionRegistry.EmgWsAttributes.USER_ID);
        if (!(roomNoAttr instanceof String roomNo) || !(userIdAttr instanceof Long userId)) {
            closeQuietly(session, CloseStatus.BAD_DATA.withReason("handshake attributes missing"));
            return;
        }
        if (!sessionRegistry.register(session, roomNo, userId)) {
            sendError(session, roomNo, 6113, "房间连接数已达上限");
            closeQuietly(session, CloseStatus.POLICY_VIOLATION.withReason("room session limit"));
            return;
        }
        Map<String, Object> snapshot = stateProvider.snapshot(roomNo, userId);
        if (snapshot == null) {
            closeQuietly(session, CloseStatus.POLICY_VIOLATION.withReason("room not available"));
            return;
        }
        long maxSeq = snapshot.get("maxSeq") instanceof Number number ? number.longValue() : 0L;
        sessionRegistry.sendToSession(session,
                EmgWsEnvelope.server(EmgWsMessageType.ROOM_STATE, maxSeq, System.currentTimeMillis(),
                        roomNo, snapshot));
        log.debug("实时连接建立：roomNo={}, userId={}, sessions={}", roomNo, userId, sessionRegistry.sessionCount(roomNo));
    }

    /**
     * 处理文本消息。
     *
     * @param session 会话
     * @param message 文本帧
     */
    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String roomNo = (String) session.getAttributes().get(EmgWsSessionRegistry.EmgWsAttributes.ROOM_NO);
        Long userId = (Long) session.getAttributes().get(EmgWsSessionRegistry.EmgWsAttributes.USER_ID);
        String userName = (String) session.getAttributes().get(EmgWsSessionRegistry.EmgWsAttributes.USER_NAME);
        if (roomNo == null || userId == null) {
            return;
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(message.getPayload());
        } catch (IOException e) {
            protocolError(roomNo, userId, "JSON 解析失败");
            return;
        }
        String rawType = root.path("type").asText(null);
        EmgWsMessageType type = EmgWsMessageType.from(rawType).orElse(null);
        if (type == null) {
            // 未知类型：忽略并计数，不断开（§14.4「旧客户端收到未知类型时忽略并计数」）
            protocolError(roomNo, userId, "未知消息类型:" + rawType);
            return;
        }
        if (!type.allowsFromClient()) {
            protocolError(roomNo, userId, "方向不允许:" + type.name());
            return;
        }
        JsonNode payloadNode = root.path("payload");
        Map<String, Object> payload = payloadNode.isObject()
                ? objectMapper.convertValue(payloadNode, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() { })
                : new LinkedHashMap<>();

        switch (type) {
            case PING -> sessionRegistry.sendToSession(session, EmgWsEnvelope.server(
                    EmgWsMessageType.PONG, 0L, System.currentTimeMillis(), roomNo,
                    Map.of("serverTime", System.currentTimeMillis())));
            case CURSOR -> handleCursor(roomNo, userId, userName, payload);
            case PLOT_VISIBLE -> handleVisible(session, roomNo, userId, userName, payload);
            case PLOT_LOCK -> handleLock(session, roomNo, userId, userName, payload);
            default -> protocolError(roomNo, userId, "服务端专用类型:" + type.name());
        }
    }

    /**
     * 连接关闭：注销会话。
     *
     * @param session 会话
     * @param status  关闭状态
     */
    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String roomNo = (String) session.getAttributes().get(EmgWsSessionRegistry.EmgWsAttributes.ROOM_NO);
        Long userId = (Long) session.getAttributes().get(EmgWsSessionRegistry.EmgWsAttributes.USER_ID);
        if (roomNo != null && userId != null) {
            sessionRegistry.unregister(session, roomNo, userId);
            log.debug("实时连接关闭：roomNo={}, userId={}, status={}", roomNo, userId, status);
        }
    }

    /**
     * 传输异常：记录并关闭。
     *
     * @param session   会话
     * @param exception 异常
     */
    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.warn("实时通道异常：sessionId={}, cause={}", session.getId(), exception.getMessage());
        closeQuietly(session, CloseStatus.SERVER_ERROR);
    }

    /**
     * 处理视图级显隐上行消息（P3 接管）。
     *
     * <p>走与 HTTP E305 相同的服务方法：判权、写 HIDE/SHOW 留痕、分配序号并广播。
     * 业务异常不关连接，回一条错误信封——实时通道上的一次越权操作不应该让席位掉线。</p>
     *
     * @param session 会话（回错误用）
     * @param roomNo  房间号
     * @param userId  用户 ID
     * @param userName 用户姓名
     * @param payload 载荷（plotId、visible）
     */
    private void handleVisible(WebSocketSession session, String roomNo, Long userId, String userName,
                               Map<String, Object> payload) {
        UUID plotId = toUuid(payload.get("plotId"));
        Boolean visible = toBoolean(payload.get("visible"));
        if (plotId == null || visible == null) {
            protocolError(roomNo, userId, "PLOT_VISIBLE 缺少 plotId/visible");
            return;
        }
        try {
            plotService.setVisible(roomNo, plotId, new EmgPlotVisibleDto(visible), userId, userName);
        } catch (EmgBizException e) {
            sendError(session, roomNo, e.getCode(), e.resolveMessage());
        } catch (RuntimeException e) {
            log.warn("实时显隐处理失败：roomNo={}, plotId={}, cause={}", roomNo, plotId, e.getMessage());
            sendError(session, roomNo, EmgErrorCode.PLATFORM_UNAVAILABLE.getCode(), "显隐处理失败");
        }
    }

    /**
     * 处理锁定/解锁上行消息（P3 接管）。
     *
     * @param session 会话
     * @param roomNo  房间号
     * @param userId  用户 ID
     * @param userName 用户姓名
     * @param payload 载荷（plotId、locked）
     */
    private void handleLock(WebSocketSession session, String roomNo, Long userId, String userName,
                            Map<String, Object> payload) {
        UUID plotId = toUuid(payload.get("plotId"));
        Boolean locked = toBoolean(payload.get("locked"));
        if (plotId == null || locked == null) {
            protocolError(roomNo, userId, "PLOT_LOCK 缺少 plotId/locked");
            return;
        }
        try {
            plotService.setLocked(roomNo, plotId, new EmgPlotLockDto(locked), userId, userName);
        } catch (EmgBizException e) {
            sendError(session, roomNo, e.getCode(), e.resolveMessage());
        } catch (RuntimeException e) {
            log.warn("实时锁定处理失败：roomNo={}, plotId={}, cause={}", roomNo, plotId, e.getMessage());
            sendError(session, roomNo, 6032, "锁定处理失败");
        }
    }

    /**
     * 处理游标：更新在线注册表并广播。
     *
     * @param roomNo   房间号
     * @param userId   用户 ID
     * @param userName 用户姓名
     * @param payload  载荷（x/y）
     */
    private void handleCursor(String roomNo, Long userId, String userName, Map<String, Object> payload) {
        Double x = toDouble(payload.get("x"));
        Double y = toDouble(payload.get("y"));
        if (x == null || y == null) {
            protocolError(roomNo, userId, "游标缺少 x/y");
            return;
        }
        presenceRegistry.updateCursor(roomNo, userId, userName, x, y);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("userId", userId);
        out.put("userName", userName);
        out.put("x", x);
        out.put("y", y);
        sessionRegistry.sendToRoom(roomNo, EmgWsEnvelope.client(EmgWsMessageType.CURSOR, 0L,
                System.currentTimeMillis(), roomNo, String.valueOf(userId), out));
    }

    /**
     * 协议错误：计数并打日志，不断开连接。
     *
     * @param roomNo 房间号
     * @param userId 用户 ID
     * @param reason 原因
     */
    private void protocolError(String roomNo, Long userId, String reason) {
        long count = protocolErrors.incrementAndGet();
        log.debug("实时通道协议错误：roomNo={}, userId={}, reason={}, total={}", roomNo, userId, reason, count);
    }

    /**
     * 累计协议错误数（监控与测试用）。
     *
     * @return 计数
     */
    public long getProtocolErrors() {
        return protocolErrors.get();
    }

    /**
     * 发送错误信封后关闭。
     *
     * @param session 会话
     * @param roomNo  房间号
     * @param code    业务码
     * @param message 提示
     */
    private void sendError(WebSocketSession session, String roomNo, int code, String message) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("code", code);
            payload.put("msg", message);
            sessionRegistry.sendToSession(session, EmgWsEnvelope.server(EmgWsMessageType.ROOM_STATE, 0L,
                    System.currentTimeMillis(), roomNo, payload));
        } catch (RuntimeException e) {
            log.debug("发送错误信封失败：{}", e.getMessage());
        }
    }

    /**
     * 静默关闭。
     *
     * @param session 会话
     * @param status  关闭状态
     */
    private void closeQuietly(WebSocketSession session, CloseStatus status) {
        try {
            if (session.isOpen()) {
                session.close(status);
            }
        } catch (IOException e) {
            log.debug("关闭会话失败：sessionId={}", session.getId());
        }
    }

    /**
     * 转 UUID。
     *
     * @param value 原值
     * @return UUID；非法或缺失返回 null
     */
    private UUID toUuid(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(String.valueOf(value));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * 转布尔。
     *
     * @param value 原值
     * @return 布尔；非法或缺失返回 null
     */
    private Boolean toBoolean(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text) {
            if ("true".equalsIgnoreCase(text)) {
                return Boolean.TRUE;
            }
            if ("false".equalsIgnoreCase(text)) {
                return Boolean.FALSE;
            }
        }
        return null;
    }

    /**
     * 转 double。
     *
     * @param value 原值
     * @return 数值；不可转换返回 null
     */
    private Double toDouble(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text) {
            try {
                return Double.parseDouble(text);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}