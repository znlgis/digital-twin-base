package com.ruoyi.emg.collab.ws;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 握手拦截器辅助逻辑测试。
 *
 * <p>依据：详设 V1.0 §3.3 表 3-3——握手参数从路径与查询串读取。这里只测纯函数部分
 * （路径取房间号、查询串解析），不启动容器：拦截器的传输细节由 Spring 负责，
 * 业务需要保证的是「路径与参数取对」。</p>
 *
 * @author 项目实施组
 */
class EmgRoomHandshakeInterceptorTest {

    @Test
    @DisplayName("从路径取出房间号，忽略额外路径段")
    void extract_room_no() {
        assertThat(EmgRoomHandshakeInterceptor.extractRoomNo("/ws/emg/room/FIRE202601130001"))
                .isEqualTo("FIRE202601130001");
        assertThat(EmgRoomHandshakeInterceptor.extractRoomNo("/ws/emg/room/ROOM/extra"))
                .isEqualTo("ROOM");
        assertThat(EmgRoomHandshakeInterceptor.extractRoomNo("/ws/emg/other/ROOM")).isEmpty();
        assertThat(EmgRoomHandshakeInterceptor.extractRoomNo(null)).isEmpty();
    }

    @Test
    @DisplayName("解析查询串并做 URL 解码")
    void parse_query() {
        Map<String, String> params = EmgRoomHandshakeInterceptor.parseQuery(
                "token=abc%2Bdef&clientId=client-1&lastSeq=42");
        assertThat(params).containsEntry("token", "abc+def")
                .containsEntry("clientId", "client-1")
                .containsEntry("lastSeq", "42");
    }

    @Test
    @DisplayName("空查询串返回空表")
    void empty_query() {
        assertThat(EmgRoomHandshakeInterceptor.parseQuery(null)).isEmpty();
        assertThat(EmgRoomHandshakeInterceptor.parseQuery("")).isEmpty();
        Map<String, String> flag = EmgRoomHandshakeInterceptor.parseQuery("enabled");
        assertThat(flag).containsEntry("enabled", "");
    }
}
