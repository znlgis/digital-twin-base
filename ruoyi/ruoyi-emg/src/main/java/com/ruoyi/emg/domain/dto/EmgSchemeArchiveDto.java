package com.ruoyi.emg.domain.dto;

/**
 * 方案归档入参（E701，详设表 6-15）。
 *
 * <p>createNew 是「另存为新方案」开关：业务方案 §5.6 允许「同一房间多次归档默认方案不变、
 * 版本递增，也可另存为新方案」，而表 6-15 没有这个字段。不加这个开关的话，
 * 「另存」只能靠改方案名实现，会产生两个同名方案却互不相关的歧义。</p>
 *
 * @param roomNo     来源房间号
 * @param schemeName 方案名称，2 至 120 字
 * @param changeNote 变更说明，可空
 * @param regionCode 行政区划代码，可空
 * @param eventType  事件类型，可空（默认取房间的事件类型）
 * @param eventRef   关联事件，可空
 * @param description 方案描述，可空
 * @param createNew  是否另存为新方案，可空（默认复用同房间同名方案）
 * @author 项目实施组
 */
public record EmgSchemeArchiveDto(String roomNo, String schemeName, String changeNote, String regionCode,
                                  String eventType, String eventRef, String description, Boolean createNew) {
}
