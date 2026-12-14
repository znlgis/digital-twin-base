package com.ruoyi.emg.domain.vo;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.OffsetDateTime;

/**
 * 版本详情（E703）：快照内容原样返回。
 *
 * <p>snapshot 用 {@code JsonNode} 而不是结构化的 plots/actions 强类型：
 * 快照是「历史产物」，其字段集随版本演进（§4.6「快照读取按快照版本号加载对应解析器，
 * 旧版本只读不迁移」）。强类型反序列化会让旧版本因为缺一个新字段而整份读不出来。
 * 需要结构化读取的调用方（如回放首帧）按需从 JsonNode 取。</p>
 *
 * @param versionNo   版本号
 * @param plotCount   图形数
 * @param actionCount 动作数
 * @param checksum    摘要
 * @param snapshotSeq 冻结时房间序号
 * @param changeNote  变更说明
 * @param createdBy   归档人
 * @param createTime  归档时间
 * @param isPublished 是否曾发布
 * @param snapshotStatus 快照文件状态
 * @param snapshot    快照正文
 * @author 项目实施组
 */
public record EmgSchemeVersionDetailVo(Integer versionNo, Integer plotCount, Integer actionCount,
                                       String checksum, Long snapshotSeq, String changeNote,
                                       Long createdBy, OffsetDateTime createTime, Boolean isPublished,
                                       String snapshotStatus, JsonNode snapshot) {
}
