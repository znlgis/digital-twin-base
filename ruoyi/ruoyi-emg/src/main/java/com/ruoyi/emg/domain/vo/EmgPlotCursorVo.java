package com.ruoyi.emg.domain.vo;

import java.util.UUID;

/**
 * 图形键集分页游标（API-E301 出参 nextCursor）。
 *
 * <p>依据：详设 V1.0 表 6-9/6-10——游标由 lastZindex 与 lastPlotId 成对组成，排序键为
 * (zindex, plotId)。为什么不用页码：标绘是高频写入，翻页期间别人插入了图形，
 * offset 分页会出现重复行或漏行；键集分页以「上一页最后一行」为锚点，插入发生在锚点之前
 * 或之后都不会影响下一页，天然免疫幻读。</p>
 *
 * <p>为什么 pair 里带 plotId：zindex 允许重复（表 5-7「允许重复」），只按 zindex 分页时
 * 同层的多条图形会在页边界被跳过或重复，必须用主键做二次排序键。</p>
 *
 * @param lastZindex 上一页最后一行的层级
 * @param lastPlotId 上一页最后一行的图形 UUID
 *
 * @author 项目实施组
 */
public record EmgPlotCursorVo(Integer lastZindex, UUID lastPlotId) {
}
