package com.ruoyi.emg.domain.vo;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 动作库出参（E401/E402/E403）。
 *
 * <p>params 解析成 Map 而不是原样返回 JSON 字符串：动作面板要按类型渲染参数字段
 * （表 5-14），字符串会让前端每处都 JSON.parse 一次。解析失败时回退为空对象，
 * 与 §4.6「枚举未知值保留原值并告警、未知字段忽略」的容错口径一致。</p>
 *
 * @param actionId   动作 ID
 * @param actionName 动作名称
 * @param actionType 动作类型
 * @param params     默认参数
 * @param category   分类
 * @param builtin    是否内置
 * @param status     状态
 * @param createTime 创建时间
 * @author 项目实施组
 */
public record EmgActionVo(Long actionId, String actionName, String actionType, Map<String, Object> params,
                          String category, Boolean builtin, String status, OffsetDateTime createTime) {
}
