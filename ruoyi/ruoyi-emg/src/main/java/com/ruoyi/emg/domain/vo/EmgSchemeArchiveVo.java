package com.ruoyi.emg.domain.vo;

/**
 * 方案归档出参（E701，详设表 6-15）。
 *
 * @param schemeId  方案主键
 * @param schemeNo  方案编号
 * @param versionNo 新版本号
 * @param plotCount 快照内图形数
 * @param actionCount 快照内动作绑定数
 * @param snapshotStatus 快照文件状态（ASYNC：异步上传中，见 Javadoc 说明）
 * @author 项目实施组
 */
public record EmgSchemeArchiveVo(Long schemeId, String schemeNo, int versionNo, int plotCount,
                                 int actionCount, String snapshotStatus) {
}
