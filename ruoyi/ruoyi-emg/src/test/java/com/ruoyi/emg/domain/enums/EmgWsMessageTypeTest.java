package com.ruoyi.emg.domain.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 实时消息类型测试。
 *
 * <p>依据：详设 V1.0 §6.10 表 6-18 与 §14.4（17 类消息、方向、只增不改）。
 * 断言类型数量与方向，避免删类型时静默破坏协议（§14.4 要求删除需跨两个版本）。</p>
 *
 * @author 项目实施组
 */
class EmgWsMessageTypeTest {

    @Test
    @DisplayName("恰好 17 类消息")
    void exactly_seventeen_types() {
        assertThat(EmgWsMessageType.values()).hasSize(17);
    }

    @Test
    @DisplayName("双向类型只允许 PLOT_VISIBLE / PLOT_LOCK / CURSOR 上行")
    void bidirectional_types() {
        assertThat(EmgWsMessageType.PLOT_VISIBLE.allowsFromClient()).isTrue();
        assertThat(EmgWsMessageType.PLOT_LOCK.allowsFromClient()).isTrue();
        assertThat(EmgWsMessageType.CURSOR.allowsFromClient()).isTrue();
        assertThat(EmgWsMessageType.PING.allowsFromClient()).isTrue();
    }

    @Test
    @DisplayName("服务端专用类型拒绝上行")
    void server_only_types() {
        assertThat(EmgWsMessageType.ROOM_STATE.allowsFromClient()).isFalse();
        assertThat(EmgWsMessageType.PLOT_ADD.allowsFromClient()).isFalse();
        assertThat(EmgWsMessageType.MEMBER_JOIN.allowsFromClient()).isFalse();
        assertThat(EmgWsMessageType.ROOM_CLOSE.allowsFromClient()).isFalse();
        assertThat(EmgWsMessageType.PONG.allowsFromClient()).isFalse();
    }

    @Test
    @DisplayName("按协议名解析，未知返回空")
    void parse_by_name() {
        assertThat(EmgWsMessageType.from("ROOM_STATE")).contains(EmgWsMessageType.ROOM_STATE);
        assertThat(EmgWsMessageType.from("cursor")).contains(EmgWsMessageType.CURSOR);
        assertThat(EmgWsMessageType.from("UNKNOWN")).isEmpty();
        assertThat(EmgWsMessageType.from(null)).isEmpty();
    }

    @Test
    @DisplayName("留痕操作类型映射到消息类型")
    void op_type_mapping() {
        assertThat(EmgWsMessageType.fromOpType("CREATE")).contains(EmgWsMessageType.PLOT_ADD);
        assertThat(EmgWsMessageType.fromOpType("MOVE")).contains(EmgWsMessageType.PLOT_UPDATE);
        assertThat(EmgWsMessageType.fromOpType("HIDE")).contains(EmgWsMessageType.PLOT_VISIBLE);
        assertThat(EmgWsMessageType.fromOpType("UNLOCK")).contains(EmgWsMessageType.PLOT_LOCK);
        assertThat(EmgWsMessageType.fromOpType("ZINDEX")).contains(EmgWsMessageType.PLOT_ZINDEX);
        assertThat(EmgWsMessageType.fromOpType("ACTION")).contains(EmgWsMessageType.PLOT_ACTION);
        assertThat(EmgWsMessageType.fromOpType("PERM")).contains(EmgWsMessageType.MEMBER_PERM);
        assertThat(EmgWsMessageType.fromOpType("WHATEVER")).isEmpty();
    }
}
