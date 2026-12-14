package com.ruoyi.emg.domain.vo;

import java.util.UUID;

/**
 * 锁定/解锁结果（API-E306 出参）。
 *
 * @param plotId 图形 UUID
 * @param locked 当前锁定状态
 * @param seq    锁定事件序号
 *
 * @author 项目实施组
 */
public record EmgPlotLockVo(UUID plotId, boolean locked, long seq) {
}
