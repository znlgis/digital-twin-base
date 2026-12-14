package com.ruoyi.emg.domain.vo;

import java.time.OffsetDateTime;

/**
 * 席位游标（API-E206）。
 *
 * <p>游标只做协同感知，不写留痕（§14.6 术语），因此它是纯实时态、允许丢失：
 * 丢失的代价只是别人的光标短暂不动，不需要为它设计补偿。</p>
 *
 * @param userId    用户 ID
 * @param userName  用户姓名
 * @param x         经度（4490 坐标系下的 X）
 * @param y         纬度（4490 坐标系下的 Y）
 * @param updatedAt 更新时间
 *
 * @author 项目实施组
 */
public record EmgCursorVo(Long userId, String userName, double x, double y, OffsetDateTime updatedAt) {
}
