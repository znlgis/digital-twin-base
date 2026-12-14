package com.ruoyi.emg.domain.vo;

/**
 * 留痕统计分组项（API-E806 出参）。
 *
 * <p>用「键 + 计数」而不是 Map：分组键可能是 op_type 或 operator_id，
 * 用统一结构让前端同一份渲染代码处理两种维度，也避免 Jackson 对数字键的可变序列化。</p>
 *
 * @param key   分组键（操作类型名或用户 ID 字符串）
 * @param label 展示名：操作类型的中文名，或操作人姓名；无法解析时为空
 * @param count 条数
 *
 * @author 项目实施组
 */
public record EmgPlotLogStatItemVo(String key, String label, long count) {
}
