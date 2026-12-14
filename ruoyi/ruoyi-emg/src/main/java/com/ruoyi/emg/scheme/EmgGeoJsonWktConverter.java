package com.ruoyi.emg.scheme;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import org.springframework.stereotype.Component;

/**
 * GeoJSON 到 WKT 的转换器（物化用）。
 *
 * <p>依据：详设 §6.8「物化为平台图层时经 SPI-02 调用批量写入要素」，而 SPI-02 的
 * {@code FeatureDto} 只接受 WKT。业务模块只允许依赖契约层（无 JTS），
 * 因此这里做一次纯文本转换：业务几何只有点/线/面三种（{@code EmgPlotType}），
 * 对应的 WKT 语法是确定的，不需要通用几何库。</p>
 *
 * <p><b>为什么不改成「让平台接受 GeoJSON」</b>：SPI-02 的契约已在 P1 冻结
 * （V1.2 §6.15.1「入参用不可变 DTO」），业务侧为了省一次转换去改契约，
 * 会让所有接入平台的模块跟着改；一次字符串拼接的成本远低于契约变更。</p>
 *
 * <p><b>坐标精度</b>：原样输出 double 的 {@link Double#toString}，不做四舍五入。
 * 详设 §4.6 表 4-8 要求「数值不降精度，不做四舍五入」——4490 的经纬度在 6 位小数后
 * 已到厘米级，截断会在面状要素的边界上产生可见偏移。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgGeoJsonWktConverter {

    private final ObjectMapper objectMapper;

    /**
     * 构造转换器。
     *
     * @param objectMapper JSON 解析器
     */
    public EmgGeoJsonWktConverter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 转换 GeoJSON 文本为 WKT。
     *
     * @param geoJson GeoJSON 文本（只含 type/coordinates）
     * @return WKT，如 {@code POINT(120.1 30.2)}
     * @throws EmgBizException 几何为空、类型不支持或坐标结构非法时抛 6115
     */
    public String toWkt(String geoJson) {
        if (geoJson == null || geoJson.isBlank()) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID, "几何为空，无法物化");
        }
        JsonNode node;
        try {
            node = objectMapper.readTree(geoJson);
        } catch (Exception e) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID, "几何不是合法 JSON", e);
        }
        return toWkt(node);
    }

    /**
     * 转换 GeoJSON 节点为 WKT。
     *
     * @param node GeoJSON 节点
     * @return WKT
     * @throws EmgBizException 类型不支持或坐标非法抛 6115
     */
    public String toWkt(JsonNode node) {
        if (node == null || !node.isObject()) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID, "几何必须是 GeoJSON 对象");
        }
        String type = text(node.get("type"));
        JsonNode coordinates = node.get("coordinates");
        if (type == null || coordinates == null) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID, "几何缺少 type 或 coordinates");
        }
        return switch (type.toUpperCase(java.util.Locale.ROOT)) {
            case "POINT" -> "POINT(" + point(coordinates) + ")";
            case "LINESTRING" -> "LINESTRING(" + line(coordinates) + ")";
            case "POLYGON" -> "POLYGON(" + polygon(coordinates) + ")";
            case "MULTIPOINT" -> "MULTIPOINT(" + multi(coordinates, this::point) + ")";
            case "MULTILINESTRING" -> "MULTILINESTRING(" + multi(coordinates, this::line) + ")";
            case "MULTIPOLYGON" -> "MULTIPOLYGON(" + multi(coordinates, this::polygon) + ")";
            default -> throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID,
                    "不支持的几何类型：" + type);
        };
    }

    /**
     * 点坐标转 WKT 片段。
     *
     * @param node 坐标数组 [x, y]
     * @return "x y"
     */
    private String point(JsonNode node) {
        if (!node.isArray() || node.size() < 2) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID, "点坐标必须是 [x, y]");
        }
        return number(node.get(0)) + " " + number(node.get(1));
    }

    /**
     * 线坐标转 WKT 片段。
     *
     * @param node 坐标数组 [[x,y], ...]
     * @return "(x y, x y, ...)"
     */
    private String line(JsonNode node) {
        if (!node.isArray() || node.size() < 2) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID, "线至少需要 2 个节点");
        }
        StringBuilder builder = new StringBuilder("(");
        for (int i = 0; i < node.size(); i++) {
            if (i > 0) {
                builder.append(", ");
            }
            builder.append(point(node.get(i)));
        }
        return builder.append(')').toString();
    }

    /**
     * 面坐标转 WKT 片段（含内环）。
     *
     * @param node 环数组 [[[x,y], ...], ...]
     * @return "((x y, ...), (...))"
     */
    private String polygon(JsonNode node) {
        if (!node.isArray() || node.isEmpty()) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID, "面至少需要 1 个环");
        }
        StringBuilder builder = new StringBuilder("(");
        for (int i = 0; i < node.size(); i++) {
            if (i > 0) {
                builder.append(", ");
            }
            builder.append(line(node.get(i)));
        }
        return builder.append(')').toString();
    }

    /**
     * 多几何坐标转 WKT 片段。
     *
     * @param node    坐标数组
     * @param handler 单几何处理器
     * @return "(..., ...)"
     */
    private String multi(JsonNode node, java.util.function.Function<JsonNode, String> handler) {
        if (!node.isArray() || node.isEmpty()) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID, "多几何不能为空");
        }
        StringBuilder builder = new StringBuilder("(");
        for (int i = 0; i < node.size(); i++) {
            if (i > 0) {
                builder.append(", ");
            }
            builder.append(handler.apply(node.get(i)));
        }
        return builder.append(')').toString();
    }

    /**
     * 读取数值并输出不带科学计数法的文本。
     *
     * @param node 数值节点
     * @return 十进制文本
     * @throws EmgBizException 非数值抛 6115
     */
    private String number(JsonNode node) {
        if (node == null || !node.isNumber()) {
            throw new EmgBizException(EmgErrorCode.PLOT_GEOMETRY_INVALID, "坐标必须是数值");
        }
        java.math.BigDecimal decimal = node.decimalValue();
        // stripTrailingZeros 让 120.100000 与 120.1 输出一致；plain 避免出现 1.2E+2
        // （PostGIS 的 WKT 解析器不接受科学计数法）
        return decimal.stripTrailingZeros().toPlainString();
    }

    /**
     * 读取文本。
     *
     * @param node 节点
     * @return 文本或 null
     */
    private String text(JsonNode node) {
        return node == null || node.isNull() ? null : node.asText();
    }
}
