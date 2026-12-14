package com.ruoyi.emg.domain.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 批量层级调整入参（API-E307，详设 V1.0 表 6-9）。
 *
 * <p>单次上限 200 条：业务方案 §5.5 表 5-7「重排粒度：单次不超过 200 条，超过则分批提交」。
 * 上限放在 DTO 注解上而不是 service 里，是为了让超限在进入事务前就被拒绝，
 * 不占用连接与事务号。</p>
 *
 * @param items 层级项，1—200 条，必填
 *
 * @author 项目实施组
 */
public record EmgPlotZindexDto(
        @NotEmpty(message = "items 不能为空")
        @Size(max = 200, message = "单次层级调整不得超过 200 条")
        @Valid List<EmgPlotZindexItem> items) {

    /**
     * 单条层级项。
     *
     * @param plotId 图形 UUID，必填
     * @param zindex 目标层级 0—9999，必填
     *
     * @author 项目实施组
     */
    public record EmgPlotZindexItem(
            @jakarta.validation.constraints.NotNull(message = "plotId 不能为空")
            java.util.UUID plotId,
            @jakarta.validation.constraints.NotNull(message = "zindex 不能为空")
            @jakarta.validation.constraints.Min(value = 0, message = "zindex 不得小于 0")
            @jakarta.validation.constraints.Max(value = 9999, message = "zindex 不得超过 9999")
            Integer zindex) {
    }
}
