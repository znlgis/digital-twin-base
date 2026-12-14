package com.ruoyi.emg.controller;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 6013 版本冲突响应体测试（详设 §8.4 表 8-4 与 §6.1 表 6-1 的交叉要求）。
 *
 * <p>§6.1 规定失败体只有 code/msg/traceId，§8.4 又要求 6013「附带最新内容」。
 * 实现口径：仅当异常 data 非空时追加 data，其余失败码保持 §6.1 的严格结构——
 * 本测试同时断言这两个方向，防止有人为了携带 data 而给所有失败体都加 data 字段。</p>
 *
 * @author 项目实施组
 */
class EmgVersionConflictDataTest {

    private final EmgExceptionHandler handler = new EmgExceptionHandler();

    @Test
    @DisplayName("6013 携带 data.plot（最新图形）并返回 409")
    void version_conflict_carries_latest_plot() {
        Map<String, Object> data = Map.of("plot", Map.of("plotId", "6f1c2a90", "versionNo", 3));
        ResponseEntity<AjaxResult> response = handler.handleBizException(
                new EmgBizException(EmgErrorCode.PLOT_VERSION_CONFLICT, "图形已被他人修改", data), null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).containsEntry("code", 6013);
        assertThat(response.getBody()).containsKey("data");
        @SuppressWarnings("unchecked")
        Map<String, Object> bodyData = (Map<String, Object>) response.getBody().get("data");
        assertThat(bodyData).containsKey("plot");
    }

    @Test
    @DisplayName("其他失败码不带 data，保持 §6.1 的 code/msg/traceId 结构")
    void other_failures_have_no_data() {
        ResponseEntity<AjaxResult> response = handler.handleBizException(
                new EmgBizException(EmgErrorCode.PLOT_LOCKED), null);
        assertThat(response.getBody()).doesNotContainKey("data");
    }
}
