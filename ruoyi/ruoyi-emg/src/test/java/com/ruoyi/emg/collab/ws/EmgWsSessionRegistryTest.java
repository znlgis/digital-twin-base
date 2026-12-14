package com.ruoyi.emg.collab.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgPresenceRegistry;
import com.ruoyi.emg.domain.enums.EmgWsMessageType;
import com.ruoyi.emg.domain.vo.EmgWsEnvelope;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * WebSocket 会话注册表测试。
 *
 * <p>依据：详设 V1.0 §3.3 表 3-3（单房间 50 条上限）与 §3.7（按房间串行发送）。
 * 会话用 Mockito 桩替代真实连接：注册表只关心「是否登记、是否发送、是否清理」，
 * 不关心底层帧编码。</p>
 *
 * @author 项目实施组
 */
class EmgWsSessionRegistryTest {

    private static final String ROOM_NO = "FIRE202601130001";

    private final EmgPresenceRegistry presenceRegistry = new EmgPresenceRegistry();
    private final EmgWsSessionRegistry registry =
            new EmgWsSessionRegistry(new ObjectMapper(), presenceRegistry);

    @Test
    @DisplayName("注册后计入房间连接数并标记在线")
    void register_marks_online() {
        WebSocketSession session = session(1L);
        assertThat(registry.register(session, ROOM_NO, 10086L)).isTrue();
        assertThat(registry.sessionCount(ROOM_NO)).isEqualTo(1);
        assertThat(presenceRegistry.isOnline(ROOM_NO, 10086L)).isTrue();
    }

    @Test
    @DisplayName("单房间超过 50 条拒绝新连接")
    void reject_over_limit() {
        for (int i = 0; i < 50; i++) {
            assertThat(registry.register(session((long) i), ROOM_NO, 10086L)).isTrue();
        }
        assertThat(registry.register(session(99L), ROOM_NO, 10086L)).isFalse();
        assertThat(registry.sessionCount(ROOM_NO)).isEqualTo(50);
    }

    @Test
    @DisplayName("广播到房间内全部在线会话，已关闭会话被移除")
    void send_to_room() throws Exception {
        WebSocketSession alive = session(1L);
        WebSocketSession dead = session(2L);
        when(dead.isOpen()).thenReturn(false);
        registry.register(alive, ROOM_NO, 10086L);
        registry.register(dead, ROOM_NO, 10087L);

        EmgWsEnvelope envelope = EmgWsEnvelope.server(EmgWsMessageType.LOG_APPEND, 9L,
                System.currentTimeMillis(), ROOM_NO, Map.of("logId", 1L));
        assertThat(registry.sendToRoom(ROOM_NO, envelope)).isTrue();

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(alive, times(1)).sendMessage(captor.capture());
        assertThat(captor.getValue().getPayload()).contains("\"type\":\"LOG_APPEND\"").contains("\"seq\":9");
        assertThat(registry.sessionCount(ROOM_NO)).isEqualTo(1);
    }

    @Test
    @DisplayName("房间无会话时广播返回 false")
    void send_to_empty_room() {
        assertThat(registry.sendToRoom(ROOM_NO, EmgWsEnvelope.server(EmgWsMessageType.PING, 1L, 1L,
                ROOM_NO, Map.of()))).isFalse();
    }

    @Test
    @DisplayName("关闭房间断开全部连接并清理在线态")
    void close_room() throws Exception {
        WebSocketSession session = session(1L);
        registry.register(session, ROOM_NO, 10086L);
        registry.closeRoom(ROOM_NO, "房主已关闭房间");
        verify(session).close(any());
        assertThat(registry.sessionCount(ROOM_NO)).isZero();
        assertThat(presenceRegistry.isOnline(ROOM_NO, 10086L)).isFalse();
    }

    @Test
    @DisplayName("踢出用户只断开该用户的连接")
    void close_user() throws Exception {
        // 会话属性里的 userId 必须与 register 传的 userId 一致：清理逻辑按属性判归属
        WebSocketSession target = session(10086L);
        WebSocketSession other = session(10087L);
        registry.register(target, ROOM_NO, 10086L);
        registry.register(other, ROOM_NO, 10087L);
        registry.closeUser(ROOM_NO, 10086L, "removed");
        verify(target).close(any());
        assertThat(registry.sessionCount(ROOM_NO)).isEqualTo(1);
        assertThat(presenceRegistry.isOnline(ROOM_NO, 10086L)).isFalse();
        assertThat(presenceRegistry.isOnline(ROOM_NO, 10087L)).isTrue();
    }

    @Test
    @DisplayName("注销连接：同一用户多端连接时最后一条断开才离线")
    void unregister_keeps_online_when_other_session_remains() {
        // 同一用户两个独立会话对象（多端登录），属性 userId 相同
        WebSocketSession first = session(10086L);
        WebSocketSession second = session(10086L);
        registry.register(first, ROOM_NO, 10086L);
        registry.register(second, ROOM_NO, 10086L);
        registry.unregister(first, ROOM_NO, 10086L);
        assertThat(presenceRegistry.isOnline(ROOM_NO, 10086L)).isTrue();
        registry.unregister(second, ROOM_NO, 10086L);
        assertThat(presenceRegistry.isOnline(ROOM_NO, 10086L)).isFalse();
    }

    /**
     * 会话桩。
     *
     * @param userId 用户 ID
     * @return 会话
     */
    private WebSocketSession session(Long userId) {
        WebSocketSession session = mock(WebSocketSession.class);
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(EmgWsSessionRegistry.EmgWsAttributes.USER_ID, userId);
        attributes.put(EmgWsSessionRegistry.EmgWsAttributes.ROOM_NO, ROOM_NO);
        when(session.getAttributes()).thenReturn(attributes);
        when(session.isOpen()).thenReturn(true);
        when(session.getId()).thenReturn("session-" + userId + "-" + System.nanoTime());
        return session;
    }
}
