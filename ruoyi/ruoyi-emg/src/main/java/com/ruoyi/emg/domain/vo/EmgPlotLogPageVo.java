package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 留痕分页结果（API-E801 出参）。
 *
 * <p>与图形分页（E301）不同，留痕允许 offset 分页：留痕只增不改，写入发生在「现在」，
 * 历史区间内的行不会因新写入而移动；且筛选条件（人/类型/时间）需要 total 让操作员
 * 判断「本次复盘看了多少条」。这也与详设 §6.9「分页展示」的措辞一致。</p>
 *
 * @param rows     当前页
 * @param total    命中总数
 * @param pageNum  页码，从 1 开始
 * @param pageSize 每页条数
 *
 * @author 项目实施组
 */
public record EmgPlotLogPageVo(List<EmgPlotLogRowVo> rows, long total, int pageNum, int pageSize) {
}
