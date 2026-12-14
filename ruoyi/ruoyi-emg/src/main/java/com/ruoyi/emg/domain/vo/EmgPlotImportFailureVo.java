package com.ruoyi.emg.domain.vo;

import java.util.UUID;

/**
 * 导入失败明细（API-E311 出参 failedItems）。
 *
 * <p>失败项不阻塞其余条目（§6.5 导入段），因此必须能定位到具体条目：index 是文件内的
 * 数组下标（从 0 开始），plotId 在文件里带主键时回填，便于前端高亮到具体行。</p>
 *
 * @param index  文件内下标，0 起
 * @param plotId 图形 UUID；无法解析时为空
 * @param reason 失败原因（可直接展示）
 *
 * @author 项目实施组
 */
public record EmgPlotImportFailureVo(int index, UUID plotId, String reason) {
}
