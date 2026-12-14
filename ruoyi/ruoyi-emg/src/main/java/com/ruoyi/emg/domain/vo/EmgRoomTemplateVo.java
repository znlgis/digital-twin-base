package com.ruoyi.emg.domain.vo;

import java.util.Map;

/**
 * 事件模板出参（E601/E602/E603）。
 *
 * @param templateId   模板 ID
 * @param templateName 模板名称
 * @param eventType    事件类型
 * @param iconCategoryId 默认图标分类
 * @param layerSchema  图层结构
 * @param colorScheme  配色方案
 * @param isDefault    是否默认
 * @param scope        作用域
 * @param status       状态
 * @author 项目实施组
 */
public record EmgRoomTemplateVo(Long templateId, String templateName, String eventType,
                                Long iconCategoryId, Map<String, Object> layerSchema,
                                Map<String, Object> colorScheme, Boolean isDefault, String scope,
                                String status) {
}
