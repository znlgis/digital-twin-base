package com.ruoyi.emg.controller;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;


import static org.assertj.core.api.Assertions.assertThat;

/**
 * 业务异常处理器测试。
 *
 * <p>依据：详设 V1.0 §6.1 表 6-1（失败体 code、msg、traceId，不含 data）与
 * 业务方案 §14.1 末段的 HTTP 收敛规则。</p>
 *
 * <p>测试直接调用处理器方法而不过 Spring MVC：处理器本身没有任何容器依赖，
 * 传 null request 即可覆盖「异步线程无请求」的分支，比起 MockMvc 更快也更聚焦。</p>
 *
 * @author 项目实施组
 */
class EmgExceptionHandlerTest {

    private final EmgExceptionHandler handler = new EmgExceptionHandler();

    @Test
    @DisplayName("未列入白名单的业务码返回 HTTP 200，业务码放响应体")
    void non_whitelisted_code_returns_200_with_body_code() {
        ResponseEntity<AjaxResult> response =
                handler.handleBizException(new EmgBizException(EmgErrorCode.ROOM_CLOSED), null);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("code", 6002);
        assertThat(response.getBody()).doesNotContainKey("data");
    }

    @Test
    @DisplayName("6004 口令错误返回 403")
    void password_wrong_returns_403() {
        ResponseEntity<AjaxResult> response =
                handler.handleBizException(new EmgBizException(EmgErrorCode.ROOM_PASSWORD_WRONG), null);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).containsEntry("code", 6004);
    }

    @Test
    @DisplayName("6011 图形不存在返回 404")
    void plot_not_found_returns_404() {
        ResponseEntity<AjaxResult> response =
                handler.handleBizException(new EmgBizException(EmgErrorCode.PLOT_NOT_FOUND), null);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("6013 版本冲突返回 409")
    void version_conflict_returns_409() {
        ResponseEntity<AjaxResult> response =
                handler.handleBizException(new EmgBizException(EmgErrorCode.PLOT_VERSION_CONFLICT), null);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("6031 通道重置返回 410，6032 平台不可用返回 502")
    void channel_and_platform_errors() {
        assertThat(handler.handleBizException(new EmgBizException(EmgErrorCode.CHANNEL_RESET), null)
                .getStatusCode()).isEqualTo(HttpStatus.GONE);
        assertThat(handler.handleBizException(new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE), null)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    @Test
    @DisplayName("6001 与 6018 返回 400")
    void parameter_errors_return_400() {
        assertThat(handler.handleBizException(new EmgBizException(EmgErrorCode.PARAM_INVALID), null)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(handler.handleBizException(new EmgBizException(EmgErrorCode.VALUE_OUT_OF_RANGE), null)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("detail 优先作为展示文案，缺失时用建议提示")
    void detail_wins_over_suggestion() {
        ResponseEntity<AjaxResult> withDetail =
                handler.handleBizException(new EmgBizException(EmgErrorCode.ROOM_CLOSED, "房间 A 已关闭"), null);
        assertThat(withDetail.getBody()).containsEntry("msg", "房间 A 已关闭");

        ResponseEntity<AjaxResult> withoutDetail =
                handler.handleBizException(new EmgBizException(EmgErrorCode.ROOM_CLOSED), null);
        assertThat(withoutDetail.getBody())
                .containsEntry("msg", EmgErrorCode.ROOM_CLOSED.getSuggestion());
    }

    @Test
    @DisplayName("响应体始终带非空 traceId")
    void trace_id_always_present() {
        ResponseEntity<AjaxResult> response =
                handler.handleBizException(new EmgBizException(EmgErrorCode.ROOM_CLOSED), null);
        assertThat(response.getBody()).containsKey("traceId");
        assertThat((String) response.getBody().get("traceId")).isNotBlank();
    }

    @Test
    @DisplayName("异常上绑定的 traceId 优先于生成值")
    void bound_trace_id_used() {
        EmgBizException e = new EmgBizException(EmgErrorCode.ROOM_CLOSED)
                .withTraceId("trace-abc");
        ResponseEntity<AjaxResult> response = handler.handleBizException(e, null);
        assertThat(response.getBody()).containsEntry("traceId", "trace-abc");
    }

    @Test
    @DisplayName("IllegalArgumentException 映射为 6101")
    void illegal_argument_maps_to_6101() {
        ResponseEntity<AjaxResult> response =
                handler.handleIllegalArgument(new IllegalArgumentException("pageSize 非法"), null);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("code", 6101);
        assertThat(response.getBody()).containsEntry("msg", "pageSize 非法");
    }
}
