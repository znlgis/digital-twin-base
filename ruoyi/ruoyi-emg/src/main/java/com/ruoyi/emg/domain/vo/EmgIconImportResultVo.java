package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 图标批量导入结果（E507）。
 *
 * <p>部分成功语义：逐项返回失败明细，成功的照常入库。与标绘导入（E311）保持同一口径，
 * 前端只需要一套「成功数 + 失败明细」渲染逻辑。</p>
 *
 * @param successCount 成功数
 * @param failureCount 失败数
 * @param failures     失败明细
 * @author 项目实施组
 */
public record EmgIconImportResultVo(int successCount, int failureCount,
                                    List<EmgIconImportFailureVo> failures) {

    /**
     * 单条失败明细。
     *
     * @param index    清单内下标（从 0 起）
     * @param iconCode 图标编码
     * @param message  失败原因
     * @author 项目实施组
     */
    public record EmgIconImportFailureVo(int index, String iconCode, String message) {
    }
}
