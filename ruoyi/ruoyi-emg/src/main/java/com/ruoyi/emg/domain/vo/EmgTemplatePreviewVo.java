package com.ruoyi.emg.domain.vo;

import java.util.List;
import java.util.Map;

/**
 * 模板应用预览（E610）。
 *
 * <p>预览不落库（详设 §6.7）：返回「将加载的图标分类、图层结构与配色」，
 * 建房页据此渲染缩略预览。existingPlotCount 让前端能提示「该房间已有 N 个图元，
 * 应用将跳过 M 个」——不提示的话用户无法预期重复应用的效果。</p>
 *
 * @param templateId     模板 ID
 * @param templateName   模板名称
 * @param eventType      事件类型
 * @param catalogTree    将展开的图标分类（含子分类）
 * @param layers         图层结构
 * @param colorScheme    配色方案
 * @param plotCount      模板将生成的图元数
 * @param existingPlotCount 房间内已存在的同源图元数（应用时将跳过）
 * @author 项目实施组
 */
public record EmgTemplatePreviewVo(Long templateId, String templateName, String eventType,
                                   List<EmgIconCatalogNodeVo> catalogTree,
                                   List<Map<String, Object>> layers,
                                   Map<String, Object> colorScheme,
                                   int plotCount, int existingPlotCount) {
}
