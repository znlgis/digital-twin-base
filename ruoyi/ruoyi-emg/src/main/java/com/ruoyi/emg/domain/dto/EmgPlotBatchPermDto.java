package com.ruoyi.emg.domain.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * 批量图形权限入参（API-E309，详设 V1.0 表 6-9）。
 *
 * <p>plotIds 上限 500：详设表 6-9 明确「1 至 500 个」，而业务方案表 5-7 的「批量上限 200 条」
 * 针对的是层级重排粒度。两处数字不一致时，接口入参以详设表 6-9 为准（它是接口契约），
 * 层级调整仍按 200 条限制（见 {@code EmgPlotZindexDto}）；超限统一回 6018。</p>
 *
 * <p>perms 对全部 plotIds 生效：批量授权在管理端是「选中多条 → 指定同一目标 → 提交」，
 * 若允许每条图形不同目标，接口形状会退化成逐条调用，批量接口就失去了意义。</p>
 *
 * @param plotIds 图形 UUID 列表，1—500 个，必填
 * @param perms   授权项，对所有 plotIds 生效，必填
 *
 * @author 项目实施组
 */
public record EmgPlotBatchPermDto(
        @NotEmpty(message = "plotIds 不能为空")
        @Size(max = 500, message = "单次批量授权不得超过 500 个图形")
        List<UUID> plotIds,
        @NotEmpty(message = "perms 不能为空")
        @Valid List<EmgPlotPermDto.EmgPlotPermItem> perms) {
}
