package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 图形键集分页结果（API-E301，详设 V1.0 表 6-10）。
 *
 * <p>为什么没有 total：键集分页的语义是「继续往后翻」，统计总数在 5000 图形/房间的规模下
 * 等于每次翻页都跑一次全量 count，而前端只需要知道「还有没有」。hasMore 由多取一条判断，
 * 成本恒定。</p>
 *
 * @param rows       当前页图形
 * @param nextCursor 下一页游标；hasMore 为 false 时为 null
 * @param hasMore    是否还有更多
 *
 * @author 项目实施组
 */
public record EmgPlotPageVo(List<EmgPlotVo> rows, EmgPlotCursorVo nextCursor, boolean hasMore) {
}
