package com.ruoyi.emg.domain.vo;

import java.util.List;
import java.util.UUID;

/**
 * 模板应用结果（E609）。
 *
 * <p>skippedCount 是幂等性的<b>可验证证据</b>：重复应用同一模板时
 * appliedCount=0、skippedCount=模板图元数（详设 §6.7 正文「返回结果中标注跳过数量」）。
 * 若只返回「成功」而不区分新建与跳过，重复应用无法从接口层面证明没有重复创建。</p>
 *
 * @param roomNo        房间号
 * @param templateId    模板 ID
 * @param appliedCount  本次新建图元数
 * @param skippedCount  已存在而跳过的图元数
 * @param createdPlotIds 本次新建的图形 ID
 * @param seq           留痕/广播序号
 * @author 项目实施组
 */
public record EmgTemplateApplyVo(String roomNo, Long templateId, int appliedCount, int skippedCount,
                                 List<UUID> createdPlotIds, long seq) {
}
