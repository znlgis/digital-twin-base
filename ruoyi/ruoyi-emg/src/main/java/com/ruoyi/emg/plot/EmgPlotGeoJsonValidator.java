package com.ruoyi.emg.plot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ruoyi.emg.domain.enums.EmgPlotType;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import org.springframework.stereotype.Component;


/**
 * 图形几何校验器（详设 V1.0 §4.1 表 4-2、§4.2 代码 4-1）。
 *
 * <p>服务端必须自己校验几何，不能只信前端：离线暂存、第三方导入、脚本灌数都要经过这里。
 * 校验失败统一抛 6115 并带具体原因（哪个类型、第几个点、为什么不合法），
 * 前端据此高亮问题节点——只回「图形数据无效」会让现场无法定位。</p>
 *
 * <h3>为什么不用 JTS/平台空间引擎做校验</h3>
 * 业务模块只允许依赖契约层（BoundaryTest），而几何校验只需要 JSON 层的拓扑检查：
 * 点数、闭合性、面积、坐标范围。自相交面在 §4.2 表 4-2 里对 AREA 没有要求（只要求闭合与面积非零），
 * 引入几何库会为了一个不存在的需求把 JTS 带上业务类路径。</p>
 *
 * <h3>为什么返回「规范化后的 GeoJSON」</h3>
 * 前端传进来的 geom 可能带 srid、bbox 等非标准成员。PostGIS 的 ST_GeomFromGeoJSON 只认
 * type/coordinates，多余成员在部分版本会直接报错；由本类重建一个只含 type/coordinates 的对象，
 * 既清掉噪声，也保证落库内容的字节形态稳定（§4.6「写出时做一次规范化」）。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgPlotGeoJsonValidator {

    /** 单图形顶点数上限：5000 图形 × 20 万顶点会把一次房间加载拖成几十 MB */
    private static final int MAX_POSITIONS = 20000;

    /** 坐标系：业务统一 EPSG:4490，不允许在业务侧隐式转换（§4.1） */
    private static final int SRID_4490 = 4490;

    /** 闭合判定容差：经纬度双精度下 1e-9 约 0.1 毫米，足够表达「首尾同点」 */
    private static final double CLOSE_EPSILON = 1e-9;

    /** 面积判定容差：度² 单位，1e-12 约等于 1 平方厘米，用于排除退化面 */
    private static final double AREA_EPSILON = 1e-12;

    private final ObjectMapper objectMapper;

    /**
     * 构造校验器。
     *
     * @param objectMapper JSON 序列化器（Spring Boot 全局唯一，避免自建）
     */
    public EmgPlotGeoJsonValidator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 校验并规范化几何。
     *
     * @param plotType 图形类型
     * @param geom     GeoJSON 几何
     * @return 只含 type 与 coordinates 的规范化 JSON 文本
     * @throws EmgBizException 几何为空/类型不匹配/节点不足/未闭合/面积为零/坐标越界/坐标系非 4490 时抛 6115
     */
    public String validate(EmgPlotType plotType, JsonNode geom) {
        if (plotType == null) {
            throw new EmgBizException(EmgErrorCode.PLOT_TYPE_UNSUPPORTED, "图形类型不能为空");
        }
        if (geom == null || !geom.isObject()) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID, "geom 必须是 GeoJSON 对象");
        }
        requireSrid4490(geom);
        String geoType = text(geom, "type");
        if (geoType == null) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID, "geom.type 不能为空");
        }
        JsonNode coordinates = geom.get("coordinates");
        if (coordinates == null || !coordinates.isArray()) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID, "geom.coordinates 不能为空");
        }
        switch (plotType) {
            case ICON, TEXT -> validatePoint(geoType, coordinates);
            case LINE -> validateLine(geoType, coordinates, 2);
            case POLY -> validateLine(geoType, coordinates, 3);
            case AREA -> validatePolygon(geoType, coordinates);
            default -> throw new EmgBizException(EmgErrorCode.PLOT_TYPE_UNSUPPORTED,
                    "不支持的图形类型：" + plotType);
        }
        ObjectNode normalized = objectMapper.createObjectNode();
        normalized.put("type", geoType);
        normalized.set("coordinates", coordinates);
        try {
            return objectMapper.writeValueAsString(normalized);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID, "几何序列化失败", e);
        }
    }

    /**
     * 读取 srid 并校验（缺省视为 4490）。
     *
     * @param geom 几何
     */
    private void requireSrid4490(JsonNode geom) {
        JsonNode srid = geom.get("srid");
        if (srid == null || srid.isNull()) {
            return;
        }
        if (!srid.canConvertToInt() || srid.asInt() != SRID_4490) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID,
                    "坐标系必须为 EPSG:" + SRID_4490 + "，实际为 " + srid.asText());
        }
    }

    /**
     * 校验点几何（ICON/TEXT）。
     *
     * @param geoType     几何类型
     * @param coordinates 坐标
     */
    private void validatePoint(String geoType, JsonNode coordinates) {
        if (!"Point".equals(geoType)) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID,
                    "点类图形必须使用 Point 几何，实际为 " + geoType);
        }
        requirePosition(coordinates, 0);
    }

    /**
     * 校验线几何（LINE/POLY）。
     *
     * @param geoType    几何类型
     * @param coordinates 坐标
     * @param minPoints  最少点数
     */
    private void validateLine(String geoType, JsonNode coordinates, int minPoints) {
        if (!"LineString".equals(geoType)) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID,
                    "线类图形必须使用 LineString 几何，实际为 " + geoType);
        }
        if (coordinates.size() < minPoints) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID,
                    "线类图形至少需要 " + minPoints + " 个节点，实际 " + coordinates.size() + " 个");
        }
        if (coordinates.size() > MAX_POSITIONS) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID,
                    "几何节点数超过上限 " + MAX_POSITIONS);
        }
        for (int i = 0; i < coordinates.size(); i++) {
            requirePosition(coordinates.get(i), i);
        }
    }

    /**
     * 校验面几何（AREA）：外环与内环都要求闭合且节点数不少于 4。
     *
     * @param geoType     几何类型
     * @param coordinates 环数组
     */
    private void validatePolygon(String geoType, JsonNode coordinates) {
        if (!"Polygon".equals(geoType)) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID,
                    "面类图形必须使用 Polygon 几何，实际为 " + geoType);
        }
        if (coordinates.isEmpty()) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID, "面几何至少需要一个环");
        }
        int total = 0;
        for (int ringIndex = 0; ringIndex < coordinates.size(); ringIndex++) {
            JsonNode ring = coordinates.get(ringIndex);
            if (ring == null || !ring.isArray()) {
                throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID,
                        "面几何第 " + ringIndex + " 个环不是坐标数组");
            }
            if (ring.size() < 4) {
                throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID,
                        "面几何第 " + ringIndex + " 个环至少需要 4 个节点（首尾同点）");
            }
            total += ring.size();
            for (int i = 0; i < ring.size(); i++) {
                requirePosition(ring.get(i), i);
            }
            requireClosed(ring, ringIndex);
        }
        if (total > MAX_POSITIONS) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID,
                    "几何节点数超过上限 " + MAX_POSITIONS);
        }
        requireNonZeroArea(coordinates.get(0));
    }

    /**
     * 校验单个坐标点。
     *
     * @param position 坐标节点
     * @param index    下标（用于报错定位）
     */
    private void requirePosition(JsonNode position, int index) {
        if (position == null || !position.isArray() || position.size() < 2) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID,
                    "第 " + index + " 个坐标不是至少含经纬度的数组");
        }
        for (int i = 0; i < 2; i++) {
            JsonNode ordinate = position.get(i);
            if (ordinate == null || !ordinate.isNumber() || !Double.isFinite(ordinate.asDouble())) {
                throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID,
                        "第 " + index + " 个坐标的分量不是有效数值");
            }
        }
        double x = position.get(0).asDouble();
        double y = position.get(1).asDouble();
        if (Math.abs(x) > 180.0 || Math.abs(y) > 90.0) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID,
                    "第 " + index + " 个坐标超出 EPSG:4490 经纬度范围：" + x + "," + y);
        }
    }

    /**
     * 校验环闭合。
     *
     * @param ring      环
     * @param ringIndex 环下标
     */
    private void requireClosed(JsonNode ring, int ringIndex) {
        JsonNode first = ring.get(0);
        JsonNode last = ring.get(ring.size() - 1);
        if (Math.abs(first.get(0).asDouble() - last.get(0).asDouble()) > CLOSE_EPSILON
                || Math.abs(first.get(1).asDouble() - last.get(1).asDouble()) > CLOSE_EPSILON) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID,
                    "面几何第 " + ringIndex + " 个环首尾未闭合");
        }
    }

    /**
     * 校验外环面积非零（鞋带公式，度² 单位）。
     *
     * @param ring 外环
     */
    private void requireNonZeroArea(JsonNode ring) {
        double twiceArea = 0.0;
        for (int i = 0; i < ring.size() - 1; i++) {
            JsonNode a = ring.get(i);
            JsonNode b = ring.get(i + 1);
            twiceArea += a.get(0).asDouble() * b.get(1).asDouble()
                    - b.get(0).asDouble() * a.get(1).asDouble();
        }
        if (Math.abs(twiceArea / 2.0) <= AREA_EPSILON) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID, "面几何面积为零");
        }
    }

    /**
     * 读取字符串成员。
     *
     * @param node 对象
     * @param field 字段名
     * @return 值；缺失或非字符串返回 null
     */
    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || !value.isTextual() ? null : value.asText();
    }
}