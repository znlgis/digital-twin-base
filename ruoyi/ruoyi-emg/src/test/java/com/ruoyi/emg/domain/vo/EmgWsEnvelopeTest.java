package com.ruoyi.emg.domain.vo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.domain.enums.EmgWsMessageType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

/**
 * 实时信封测试。
 *
 * <p>依据：详设 V1.0 §6.10 与 §3.3 代码 3-2——信封字段 v/type/seq/ts/roomNo/from/payload，
 * 客户端与补拉共用同一结构。这里断言字段名与不可变性，并用 Jackson 做一次序列化往返。</p>
 *
 * @author 项目实施组
 */
class EmgWsEnvelopeTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("服务端信封字段完整，版本固定 1，来源为 system")
    void server_envelope_fields() throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", "OPEN");
        EmgWsEnvelope envelope = EmgWsEnvelope.server(EmgWsMessageType.ROOM_STATE, 1024L,
                1767225600000L, "FIRE202601130001", payload);
        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(envelope));
        assertThat(json.get("v").asInt()).isEqualTo(1);
        assertThat(json.get("type").asText()).isEqualTo("ROOM_STATE");
        assertThat(json.get("seq").asLong()).isEqualTo(1024L);
        assertThat(json.get("ts").asLong()).isEqualTo(1767225600000L);
        assertThat(json.get("roomNo").asText()).isEqualTo("FIRE202601130001");
        assertThat(json.get("from").asText()).isEqualTo("system");
        assertThat(json.get("payload").get("status").asText()).isEqualTo("OPEN");
    }

    @Test
    @DisplayName("payload 不可变：外部修改不影响信封")
    void payload_is_defensive_copy() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("k", "v1");
        EmgWsEnvelope envelope = EmgWsEnvelope.server(EmgWsMessageType.PING, 1L, 1L, "ROOM", payload);
        payload.put("k", "v2");
        assertThat(envelope.getPayload()).containsEntry("k", "v1");
        assertThatThrownBy(() -> envelope.getPayload().put("k", "v3"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("payload 为空时返回空 Map 而不是 null")
    void empty_payload() {
        EmgWsEnvelope envelope = EmgWsEnvelope.server(EmgWsMessageType.PING, 0L, 0L, "ROOM", null);
        assertThat(envelope.getPayload()).isEmpty();
    }

    @Test
    @DisplayName("type 为空时拒绝构造")
    void type_required() {
        assertThatThrownBy(() -> new EmgWsEnvelope(1, " ", 1L, 1L, "ROOM", "system", Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("客户端信封带 from 与 seq=0（上行透传不占序号）")
    void client_envelope() {
        EmgWsEnvelope envelope = EmgWsEnvelope.client(EmgWsMessageType.CURSOR, 0L, 10L, "ROOM",
                "10086", Map.of("x", 1.0, "y", 2.0));
        assertThat(envelope.getFrom()).isEqualTo("10086");
        assertThat(envelope.getSeq()).isZero();
        assertThat(envelope.getPayload()).contains(entry("x", 1.0), entry("y", 2.0));
    }
}
