package com.ruoyi.emg.domain.vo;

import java.util.List;
import java.util.UUID;

/**
 * 批量授权结果（API-E309 出参）。
 *
 * <p>批量授权只广播一条 PLOT_UPDATE（业务方案 §5.5「授权提交后逐图形写 emg_plot_perm
 * 并合并广播一条 PLOT_UPDATE」），因此只返回一个 seq；逐图形的授权结果通过
 * affected 与 plotIds 表达，客户端如需明细可再走 E301 刷新。</p>
 *
 * @param plotIds   本次授权的图形 UUID 列表
 * @param perms     本次提交的授权项
 * @param affected  实际写入的授权记录数（同一目标已存在时为更新，仍计 1）
 * @param seq       合并广播的事件序号
 *
 * @author 项目实施组
 */
public record EmgPlotBatchPermVo(List<UUID> plotIds, List<EmgPlotPermEntryVo> perms, int affected, long seq) {
}
