package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 导入结果（API-E311 出参）。
 *
 * <p>返回成功数、失败明细与 seq：导入是唯一允许「部分成功」的标绘接口（§6.5），
 * 因此不能只回成功/失败两态；seq 对应集中广播的那条 PLOT_ADD，
 * 前端可用它判断自己收到的汇总消息是否属于本次导入。</p>
 *
 * @param successCount 成功写入的图形数
 * @param failedItems  失败明细，可能为空列表
 * @param seq          汇总广播的事件序号
 *
 * @author 项目实施组
 */
public record EmgPlotImportVo(int successCount, List<EmgPlotImportFailureVo> failedItems, long seq) {
}
