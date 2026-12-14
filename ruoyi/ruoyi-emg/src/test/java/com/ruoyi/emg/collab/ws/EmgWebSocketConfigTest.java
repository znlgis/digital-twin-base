package com.ruoyi.emg.collab.ws;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.socket.config.annotation.EnableWebSocket;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WebSocket 端点装配测试（静态可验证部分）。
 *
 * <p>依据：详设 V1.0 §3.1 表 3-1——{@code emg.ws.enabled} 控制实时端点。完整语义要在
 * 真实容器里跑升级请求，单测跑不了；这里验证「开关存在且默认开启」与「端点路径与文档一致」
 * 这两条前提——注解写错或路径拼错时，集成阶段会以「连不上」的形式暴露，排查成本很高。</p>
 *
 * @author 项目实施组
 */
class EmgWebSocketConfigTest {

    @Test
    @DisplayName("端点路径与详设 §3.3 一致")
    void endpoint_path() {
        assertThat(EmgWebSocketConfig.ENDPOINT_PATH).isEqualTo("/ws/emg/room/{roomNo}");
    }

    @Test
    @DisplayName("装配由 emg.ws.enabled 控制，默认开启")
    void enabled_by_property() {
        ConditionalOnProperty cond = EmgWebSocketConfig.class.getAnnotation(ConditionalOnProperty.class);
        assertThat(cond).isNotNull();
        assertThat(cond.name()).containsExactly("emg.ws.enabled");
        assertThat(cond.havingValue()).isEqualTo("true");
        assertThat(cond.matchIfMissing()).isTrue();
    }

    @Test
    @DisplayName("启用 Spring WebSocket 注解装配")
    void enable_websocket() {
        assertThat(EmgWebSocketConfig.class.isAnnotationPresent(EnableWebSocket.class)).isTrue();
    }
}
