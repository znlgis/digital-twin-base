package com.ruoyi.emg.domain.vo;

import java.time.OffsetDateTime;

/**
 * 方案版本列表行（E702）。
 *
 * @param versionId   版本 ID
 * @param versionNo   版本号
 * @param plotCount   图形数
 * @param actionCount 动作数
 * @param changeNote  变更说明
 * @param createdBy   归档人
 * @param createTime  归档时间
 * @param isPublished 是否曾发布
 * @param snapshotStatus 快照文件状态
 * @author 项目实施组
 */
public record EmgSchemeVersionVo(Long versionId, Integer versionNo, Integer plotCount, Integer actionCount,
                                 String changeNote, Long createdBy, OffsetDateTime createTime,
                                 Boolean isPublished, String snapshotStatus) {
}
