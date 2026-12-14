package com.ruoyi.emg.domain.dto;

import java.util.List;
import java.util.Map;

/**
 * 卡片模板新增/更新入参（E608）。
 *
 * <p>fields 用 {@code List<Map>} 而不是强类型：字段定义是前端渲染契约（详设 §4.4 表 4-5），
 * 服务端只校验 key 唯一、label 长度、source 取值、数量上限，
 * 其余键（format/unit/visible）交给渲染端解释，与 §4.6「未知字段忽略不报错」一致。</p>
 *
 * @param cardTplId   模板 ID，可空（空=新增）
 * @param tplName     模板名称
 * @param eventType   适用事件类型，可空
 * @param fields      字段定义，1—12 项
 * @param jumpUrlTpl  跳转地址模板，可空
 * @param status      ON/OFF，可空
 * @author 项目实施组
 */
public record EmgCardTemplateUpsertDto(Long cardTplId, String tplName, String eventType,
                                       List<Map<String, Object>> fields, String jumpUrlTpl,
                                       String status) {
}
