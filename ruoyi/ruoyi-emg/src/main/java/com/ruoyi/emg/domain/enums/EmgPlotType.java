package com.ruoyi.emg.domain.enums;

import java.util.Optional;

/**
 * 图形类型（用于 P3 标绘域，B0 只登记口径）。
 *
 * <p>与 DDL 的 ck_emg_plot_type 逐字一致；B0 不产生图形，
 * 但房间模板（P4）与前端工具条需要这份枚举才能对齐取值。</p>
 *
 * @author 项目实施组
 */
public enum EmgPlotType {

    /** 图标 */
    ICON,

    /** 线 */
    LINE,

    /** 折线 */
    POLY,

    /** 面 */
    AREA,

    /** 文本 */
    TEXT;

    /**
     * 按库内/接口字符串解析图形类型。
     *
     * <p>放在枚举里而不是各 service 各写一份：图形类型同时出现在创建、修改、导入与
     * 几何校验四个入口，解析口径（大小写不敏感、去空白）必须完全一致，
     * 否则导入能过、创建却报 6015 这类不一致会非常难排查。</p>
     *
     * @param code 类型名
     * @return 解析结果；null 或未知返回 {@link Optional#empty()}（调用方应回 6015）
     */
    public static Optional<EmgPlotType> fromCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        String normalized = code.trim().toUpperCase(java.util.Locale.ROOT);
        for (EmgPlotType value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}