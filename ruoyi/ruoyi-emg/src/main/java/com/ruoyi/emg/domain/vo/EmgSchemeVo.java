package com.ruoyi.emg.domain.vo;

import java.time.OffsetDateTime;

/**
 * 方案列表行（E708）。
 *
 * <p>不含快照正文：列表页展示方案编号、名称、类型、当前版本、状态、发布人等摘要字段，
 * 一页 20 行各带 MB 级快照会让检索 P95 直接失控（§6.8 的 1 秒指标）。
 * 需要正文走 E703 版本详情。</p>
 *
 * @param schemeId       方案 ID
 * @param schemeNo       方案编号
 * @param schemeName     方案名称
 * @param eventType      事件类型
 * @param eventRef       关联事件
 * @param regionCode     区划码
 * @param description    描述
 * @param roomId         来源房间 ID
 * @param roomNo         来源房间号，可空
 * @param status         状态
 * @param currentVersion 当前版本
 * @param publisherId    发布人
 * @param publishTime    发布时间
 * @param createdBy      创建人
 * @param createTime     创建时间
 * @param materializeStatus 物化状态
 * @author 项目实施组
 */
public record EmgSchemeVo(Long schemeId, String schemeNo, String schemeName, String eventType,
                          String eventRef, String regionCode, String description, Long roomId,
                          String roomNo, String status, Integer currentVersion, Long publisherId,
                          OffsetDateTime publishTime, Long createdBy, OffsetDateTime createTime,
                          String materializeStatus) {
}
