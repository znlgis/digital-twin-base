package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 在线状态出参（API-E206）。
 *
 * @param onlineCount 在线人数
 * @param cursors     各席位游标坐标，无数据时为空集合
 *
 * @author 项目实施组
 */
public record EmgPresenceVo(int onlineCount, List<EmgCursorVo> cursors) {
}
