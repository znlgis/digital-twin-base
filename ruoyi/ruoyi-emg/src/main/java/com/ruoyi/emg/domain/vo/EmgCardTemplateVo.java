package com.ruoyi.emg.domain.vo;

import java.util.List;
import java.util.Map;

/**
 * 卡片模板出参（E607/E608）。
 *
 * @param cardTplId  模板 ID
 * @param tplName    模板名称
 * @param eventType  适用事件类型
 * @param fields     字段定义（原样透传，渲染端解释）
 * @param jumpUrlTpl 跳转地址模板
 * @param scope      作用域
 * @param status     状态
 * @author 项目实施组
 */
public record EmgCardTemplateVo(Long cardTplId, String tplName, String eventType,
                                List<Map<String, Object>> fields, String jumpUrlTpl,
                                String scope, String status) {
}
