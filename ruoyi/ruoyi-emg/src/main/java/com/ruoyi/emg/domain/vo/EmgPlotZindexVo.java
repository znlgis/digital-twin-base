package com.ruoyi.emg.domain.vo;

import java.util.List;
import java.util.UUID;

/**
 * 批量层级调整结果（API-E307 出参）。
 *
 * <p>返回应用后的层级列表（含服务端最终值）：表 5-7 允许层级重复且以 seq 决定最终顺序，
 * 前端必须按服务端返回的层级重绘，不能沿用本地拖拽时的临时值。</p>
 *
 * @param items 应用后的层级项
 * @param seq   层级调整事件序号
 *
 * @author 项目实施组
 */
public record EmgPlotZindexVo(List<Item> items, long seq) {

    /**
     * 层级项。
     *
     * @param plotId 图形 UUID
     * @param zindex 应用后的层级
     *
     * @author 项目实施组
     */
    public record Item(UUID plotId, Integer zindex) {
    }
}
