package com.ruoyi.emg.domain.vo;

import java.time.OffsetDateTime;

/**
 * 建房出参（API-E101，详设 §6.3 表 6-5）。
 *
 * <p>额外带 status：前端创建成功后要直接进入工作台，需要知道房间处于「待开启」还是
 * 「进行中」，否则工作台会在首次拉详情前显示错误的状态标签。</p>
 *
 * @param roomId   房间主键
 * @param roomNo   生成的房间号
 * @param status   房间状态
 * @param expireAt 到期时间（ISO 8601 带时区）
 *
 * @author 项目实施组
 */
public record EmgRoomCreateVo(Long roomId, String roomNo, String status, OffsetDateTime expireAt) {
}
