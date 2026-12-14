package com.ruoyi.emg.domain.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 业务错误码契约测试。
 *
 * <p>依据：业务方案 V1.0 §14.1 表 14-1/14-2/14-3 与详设 V1.0 §14.1。
 * 断言分四类：数量与分段完整、码值唯一、文案非空、HTTP 收敛规则逐条正确。</p>
 *
 * <p><b>为什么要逐码断言 HTTP 状态</b>：错误码与状态码是两套契约，
 * 前端拦截器按状态码分层、按业务码出文案。若有人「顺手」把 6002 改成 409，
 * 网关日志的 4xx 比例会突然变化，而所有业务测试仍然是绿的——只有这张表能拦住。</p>
 *
 * @author 项目实施组
 */
class EmgErrorCodeTest {

    @Test
    @DisplayName("码表共 51 项：32 业务语义 + 10 通用传输 + 9 业务补充")
    void code_table_has_expected_segments() {
        long business = java.util.Arrays.stream(EmgErrorCode.values())
                .filter(EmgErrorCode::isBusinessSemantic).count();
        long transport = java.util.Arrays.stream(EmgErrorCode.values())
                .filter(EmgErrorCode::isTransport).count();
        long supplement = java.util.Arrays.stream(EmgErrorCode.values())
                .filter(EmgErrorCode::isBusinessSupplement).count();
        assertThat(business).as("6001—6032 业务语义段").isEqualTo(32);
        assertThat(transport).as("6101—6110 通用传输段").isEqualTo(10);
        assertThat(supplement).as("6111—6119 业务补充段").isEqualTo(9);
        assertThat(EmgErrorCode.values()).hasSize(51);
    }

    @Test
    @DisplayName("6001—6032 连续无缺号、无插号")
    void business_codes_are_contiguous() {
        Set<Integer> codes = new HashSet<>();
        for (EmgErrorCode value : EmgErrorCode.values()) {
            if (value.isBusinessSemantic()) {
                codes.add(value.getCode());
            }
        }
        for (int code = 6001; code <= 6032; code++) {
            assertThat(codes).as("业务语义码 %d 必须登记", code).contains(code);
        }
        assertThat(codes).hasSize(32);
    }

    @Test
    @DisplayName("6101—6110、6111—6119 连续无缺号")
    void transport_and_supplement_codes_are_contiguous() {
        Set<Integer> transport = new HashSet<>();
        Set<Integer> supplement = new HashSet<>();
        for (EmgErrorCode value : EmgErrorCode.values()) {
            if (value.isTransport()) {
                transport.add(value.getCode());
            }
            if (value.isBusinessSupplement()) {
                supplement.add(value.getCode());
            }
        }
        for (int code = 6101; code <= 6110; code++) {
            assertThat(transport).as("通用传输码 %d 必须登记", code).contains(code);
        }
        for (int code = 6111; code <= 6119; code++) {
            assertThat(supplement).as("业务补充码 %d 必须登记", code).contains(code);
        }
    }

    @Test
    @DisplayName("码值唯一且含义、建议提示均非空")
    void codes_are_unique_and_texts_present() {
        Set<Integer> seen = new HashSet<>();
        for (EmgErrorCode value : EmgErrorCode.values()) {
            assertThat(seen.add(value.getCode())).as("码值重复：%d", value.getCode()).isTrue();
            assertThat(value.getMeaning()).as("%d 含义不能为空", value.getCode()).isNotBlank();
            assertThat(value.getSuggestion()).as("%d 建议提示不能为空", value.getCode()).isNotBlank();
        }
    }

    @Test
    @DisplayName("HTTP 状态按方案 §14.1 末段收敛")
    void http_status_follows_whitelist() {
        Map<Integer, Integer> expected = new HashMap<>();
        expected.put(6001, 400);
        expected.put(6018, 400);
        for (int code = 6007; code <= 6010; code++) {
            expected.put(code, 403);
        }
        expected.put(6004, 403);
        expected.put(6016, 403);
        expected.put(6017, 403);
        expected.put(6011, 404);
        expected.put(6020, 404);
        expected.put(6023, 404);
        expected.put(6025, 404);
        expected.put(6013, 409);
        expected.put(6019, 409);
        expected.put(6026, 409);
        expected.put(6031, 410);
        expected.put(6032, 502);
        for (EmgErrorCode value : EmgErrorCode.values()) {
            int expect = expected.getOrDefault(value.getCode(), 200);
            assertThat(value.getHttpStatus())
                    .as("错误码 %d 的 HTTP 状态应为 %d，实际 %d", value.getCode(), expect,
                            value.getHttpStatus())
                    .isEqualTo(expect);
        }
    }

    @Test
    @DisplayName("6002/6003/6030 等未列入白名单的码一律 200")
    void non_whitelisted_codes_return_200() {
        assertThat(EmgErrorCode.ROOM_CLOSED.getHttpStatus()).isEqualTo(200);
        assertThat(EmgErrorCode.ROOM_EXPIRED.getHttpStatus()).isEqualTo(200);
        assertThat(EmgErrorCode.REPLAY_SEQ_OUT_OF_RANGE.getHttpStatus()).isEqualTo(200);
        assertThat(EmgErrorCode.TRANSPORT_PAGE_INVALID.getHttpStatus()).isEqualTo(200);
        assertThat(EmgErrorCode.ROOM_MEMBER_FULL.getHttpStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("按数值反查可往返，未登记返回空")
    void lookup_round_trip() {
        for (EmgErrorCode value : EmgErrorCode.values()) {
            assertThat(EmgErrorCode.of(value.getCode())).contains(value);
        }
        assertThat(EmgErrorCode.of(6999)).isEmpty();
    }

    @Test
    @DisplayName("关键码的含义与建议提示与方案表一致")
    void key_codes_keep_documented_texts() {
        assertThat(EmgErrorCode.ROOM_CLOSED.getMeaning()).isEqualTo("房间已关闭");
        assertThat(EmgErrorCode.ROOM_CLOSED.getSuggestion()).isEqualTo("房间已关闭，仅可查看");
        assertThat(EmgErrorCode.ROOM_PASSWORD_LOCKED.getSuggestion()).isEqualTo("已锁定，请 5 分钟后再试");
        assertThat(EmgErrorCode.PLATFORM_UNAVAILABLE.getSuggestion()).isEqualTo("平台服务暂不可用");
        assertThat(EmgErrorCode.INVITE_TARGET_NOT_FOUND.getSuggestion()).isEqualTo("邀请对象无效");
    }
}
