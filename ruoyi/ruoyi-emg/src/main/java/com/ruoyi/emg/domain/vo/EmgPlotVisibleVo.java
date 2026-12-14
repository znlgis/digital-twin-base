package com.ruoyi.emg.domain.vo;

import java.util.UUID;

/**
 * 视图级显隐结果（API-E305 出参）。
 *
 * <p>回显目标状态而不是让前端自己翻转：显隐是房间级共享状态，多个席位可能同时操作，
 * 服务端回什么就是什么，前端不需要猜。</p>
 *
 * @param plotId  图形 UUID
 * @param visible 当前显示状态
 * @param seq     显隐事件序号
 *
 * @author 项目实施组
 */
public record EmgPlotVisibleVo(UUID plotId, boolean visible, long seq) {
}
