package com.ruoyi.emg.domain.vo;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 图形动作绑定出参（E405）。
 *
 * <p>出参同时带 bindId 与 seq（详设 §6.6 正文「出参包含 bindId 与生效序号，
 * 前端据此在本地动画队列中插入播放任务」），并附带当前图形的生效绑定列表：
 * 前端据此直接替换该图形的动效队列，不必再拉一次。</p>
 *
 * @param bindId     本次绑定 ID
 * @param plotId     图形 UUID
 * @param actionId   动作 ID
 * @param actionType 动作类型
 * @param durationMs 播放时长
 * @param loopCount  循环次数
 * @param params     生效参数（动作默认参数与覆盖值合并后的结果）
 * @param bindings   该图形当前全部生效绑定
 * @param seq        留痕/广播序号
 * @author 项目实施组
 */
public record EmgActionBindVo(Long bindId, UUID plotId, Long actionId, String actionType, Integer durationMs,
                              Integer loopCount, Map<String, Object> params, List<EmgActionBindItem> bindings,
                              long seq) {

    /**
     * 绑定摘要（用于 PLOT_ACTION 载荷与出参列表）。
     *
     * @param bindId     绑定 ID
     * @param actionId   动作 ID
     * @param actionName 动作名称
     * @param actionType 动作类型
     * @param durationMs 播放时长
     * @param loopCount  循环次数
     * @param params     生效参数
     * @author 项目实施组
     */
    public record EmgActionBindItem(Long bindId, Long actionId, String actionName, String actionType,
                                    Integer durationMs, Integer loopCount, Map<String, Object> params) {
    }
}
