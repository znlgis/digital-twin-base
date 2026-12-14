package com.ruoyi.emg.domain.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.Map;
import java.util.UUID;

/**
 * 新增图形入参（API-E302，详设 V1.0 表 6-9）。
 *
 * <p>plotId 由前端预生成而不是服务端分配：离线暂存、断线重连后重提同一图形时，
 * 主键稳定才能做到「重复提交返回 6104」而不是产生两个图形（§4.1 正文）。</p>
 *
 * <p>geom 用 {@link JsonNode} 接收：GeoJSON 的形状随图形类型变化（Point/LineString/Polygon），
 * 定义成强类型 DTO 会逼出三套互斥的字段，反而让「类型与几何不匹配」的校验分散到 Jackson 反序列化里；
 * 保持通用 JSON 后，类型与几何的一致性统一由 {@code EmgPlotGeoJsonValidator} 判定并回 6115。
 * 若 geom 内带 srid，只接受 4490（§4.1「坐标系不允许在业务侧隐式转换」）。</p>
 *
 * @param plotId   图形 UUID，必填
 * @param plotType 图形类型：ICON/LINE/POLY/AREA/TEXT，必填
 * @param geom     GeoJSON 几何，必填
 * @param style    样式对象，可空（落库为 {}）
 * @param iconId   图标 ID，ICON 类型应提供，可空
 * @param textId   文本模板 ID，TEXT 类型应提供，可空
 * @param zindex   层级 0—9999，可空默认 100
 * @param permScope 权限作用域 PUBLIC/DEPT/CUSTOM，可空默认 PUBLIC
 * @param cardTplId 卡片模板 ID，可空
 *
 * @author 项目实施组
 */
public record EmgPlotCreateDto(
        @NotNull(message = "plotId 不能为空") UUID plotId,
        @NotBlank(message = "plotType 不能为空") String plotType,
        @NotNull(message = "geom 不能为空") JsonNode geom,
        Map<String, Object> style,
        Long iconId,
        Long textId,
        @Min(value = 0, message = "zindex 不得小于 0")
        @Max(value = 9999, message = "zindex 不得超过 9999") Integer zindex,
        String permScope,
        Long cardTplId) {
}
