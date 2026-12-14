package com.ruoyi.emg.domain.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 锁定/解锁入参（API-E306，详设 V1.0 表 6-9）。
 *
 * <p>显式传目标状态而不是「切换」：切换语义在并发下不可重放——两个席位同时点「锁定」
 * 会得到一次锁定加一次解锁，最终状态取决于到达顺序，而用户预期是「锁定」。
 * 传入目标值后重复请求是幂等的。</p>
 *
 * @param locked true 锁定、false 解锁，必填
 *
 * @author 项目实施组
 */
public record EmgPlotLockDto(@NotNull(message = "locked 不能为空") Boolean locked) {
}
