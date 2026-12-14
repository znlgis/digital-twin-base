package com.ruoyi.emg.domain.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 视图级显隐入参（API-E305，详设 V1.0 表 6-9）。
 *
 * <p>只带一个布尔值：显隐是房间级共享状态，不涉及几何、样式与版本号（§5.5 F7-04），
 * 也没有「只对某些席位隐藏」的语义——若需要按席位区分，应使用图形级权限而不是显隐。</p>
 *
 * @param visible true 显示、false 隐藏，必填
 *
 * @author 项目实施组
 */
public record EmgPlotVisibleDto(@NotNull(message = "visible 不能为空") Boolean visible) {
}
