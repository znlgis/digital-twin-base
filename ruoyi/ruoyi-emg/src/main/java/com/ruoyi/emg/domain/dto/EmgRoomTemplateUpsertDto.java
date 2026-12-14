package com.ruoyi.emg.domain.dto;

import java.util.Map;

/**
 * 事件模板新增/更新入参（E602/E603）。
 *
 * <p>layerSchema 结构：{@code {"layers":[{"key","name","visible","plots":[{"key","name","plotType",
 * "geom","style"}]}]}}。E609 的幂等键（房间 + 模板 + 图层 key + 图元 key）从这里派生，
 * 因此 key 是必填项：没有稳定 key 就无法判断「已存在」与「新图元」。</p>
 *
 * @param templateId   模板 ID，可空（空=新增）
 * @param templateName 模板名称
 * @param eventType    事件类型
 * @param iconCategoryId 默认图标分类，可空
 * @param layerSchema  图层结构
 * @param colorScheme  配色方案，可空
 * @param isDefault    是否设为该类型默认模板，可空
 * @param status       ON/OFF，可空
 * @author 项目实施组
 */
public record EmgRoomTemplateUpsertDto(Long templateId, String templateName, String eventType,
                                       Long iconCategoryId, Map<String, Object> layerSchema,
                                       Map<String, Object> colorScheme, Boolean isDefault,
                                       String status) {
}
