package com.ruoyi.emg.domain.vo;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 信息卡片渲染数据（API-E310 出参）。
 *
 * <p>依据：详设 V1.0 §4.4 表 4-5 与代码 4-3。fields 已经是「按模板取值后」的结果，
 * 而不是模板定义：卡片弹窗必须在 2 秒内出内容，让前端再拿模板逐字段取一次值会翻倍延迟；
 * 接口类字段（source=api）本期由模板解析方取值，超时降级为占位符（§4.4 末段）。</p>
 *
 * <p>jumpUrl 只允许站内相对路径：外链协议头会绕过平台审计与令牌校验，§4.4 明确要求拒绝。</p>
 *
 * @param plotId   图形 UUID
 * @param cardTplId 卡片模板 ID
 * @param tplName  模板名，可空
 * @param eventType 事件类型，可空
 * @param fields   已取值的字段数组（key/label/value/unit 等）
 * @param jumpUrl  渲染后的站内跳转地址，可空
 *
 * @author 项目实施组
 */
public record EmgPlotCardVo(UUID plotId, Long cardTplId, String tplName, String eventType,
                            List<Map<String, Object>> fields, String jumpUrl) {
}
