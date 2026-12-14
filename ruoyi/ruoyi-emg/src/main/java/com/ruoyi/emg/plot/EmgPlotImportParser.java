package com.ruoyi.emg.plot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.domain.dto.EmgPlotCreateDto;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgPlotImportFailureVo;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 标绘导入解析器（API-E311）。
 *
 * <p>支持三种输入形态，覆盖「导出再导入」「第三方 GeoJSON」「逐条对象数组」三类实际场景：</p>
 * <ol>
 *   <li>{@code {"plots": [...]}}：本系统 E312 导出的结构；</li>
 *   <li>顶层数组 {@code [...]}：脚本或人工整理的对象数组；</li>
 *   <li>GeoJSON {@code FeatureCollection} / {@code Feature}：从 GIS 工具导出的通用格式，
 *       图形属性放在 {@code properties} 里（plotType、zindex、style…）。</li>
 * </ol>
 *
 * <h3>为什么解析失败按「条目」而不是「整份文件」</h3>
 * 详设 §6.5 导入段明确「失败条目不阻塞其余条目」。整份拒绝会让一个坏条目毁掉
 * 几千条合法数据；按条目收集失败明细后由服务层统一返回 failedItems。</p>
 *
 * <h3>为什么缺失 plotId 时由服务端生成</h3>
 * 交互标绘要求前端预生成 UUID（离线暂存需要稳定主键），但导入是单向批量操作，
 * 第三方 GeoJSON 通常没有主键。此时生成 UUID 不会破坏幂等——同一份文件重复导入
 * 本来就会被当成两批新图形，幂等键在上传请求层（详设 §6.11 标绘导入按请求标识去重）。</p>
 *
 * <h3>为什么解析层不校验几何</h3>
 * 几何校验依赖图形类型（Point/LineString/Polygon 与 ICON/LINE/POLY/AREA/TEXT 的对应），
 * 且需要统一的 6115 错误码与中文原因；那部分在 {@code EmgPlotGeoJsonValidator} 里，
 * 服务层逐条调用并把异常转成 failedItems。本类只做「结构解析」。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgPlotImportParser {

    private final ObjectMapper objectMapper;

    /**
     * 构造解析器。
     *
     * @param objectMapper JSON 序列化器
     */
    public EmgPlotImportParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 解析导入内容。
     *
     * @param content 文件字节
     * @param fileName 文件名（仅用于错误提示，可空）
     * @return 解析结果：可继续校验的条目 + 结构层失败明细
     * @throws EmgBizException 文件不是合法 JSON 或不支持的顶层结构时抛 6106
     */
    public EmgPlotImportParseResult parse(byte[] content, String fileName) {
        if (content == null || content.length == 0) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "导入文件为空");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(content);
        } catch (IOException e) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID,
                    "导入文件不是合法 JSON" + (fileName == null ? "" : "：" + fileName), e);
        }
        List<JsonNode> nodes = new ArrayList<>();
        List<EmgPlotImportFailureVo> failures = new ArrayList<>();
        if (root == null || root.isNull()) {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID, "导入文件内容为空");
        }
        if (root.isArray()) {
            root.forEach(nodes::add);
        } else if (root.isObject() && root.get("plots") != null && root.get("plots").isArray()) {
            root.get("plots").forEach(nodes::add);
        } else if (root.isObject() && "FeatureCollection".equals(text(root, "type"))) {
            JsonNode features = root.get("features");
            if (features == null || !features.isArray()) {
                throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID,
                        "FeatureCollection 缺少 features 数组");
            }
            features.forEach(nodes::add);
        } else if (root.isObject() && "Feature".equals(text(root, "type"))) {
            nodes.add(root);
        } else {
            throw new EmgBizException(EmgErrorCode.TRANSPORT_FILE_INVALID,
                    "仅支持 {\"plots\":[...]}、顶层数组或 GeoJSON FeatureCollection");
        }
        List<EmgPlotImportItem> items = new ArrayList<>(nodes.size());
        for (int index = 0; index < nodes.size(); index++) {
            JsonNode node = nodes.get(index);
            try {
                items.add(new EmgPlotImportItem(index, toCreateDto(node)));
            } catch (IllegalArgumentException e) {
                failures.add(new EmgPlotImportFailureVo(index, plotIdOf(node), e.getMessage()));
            }
        }
        return new EmgPlotImportParseResult(items, failures);
    }

    /**
     * 单个节点转创建入参。
     *
     * <p>Feature 与普通对象共用一套属性读取：Feature 的属性优先从 properties 读，
     * 几何取 geometry；普通对象直接读自身字段（兼容「导出再导入」的结构）。</p>
     *
     * @param node 节点
     * @return 创建入参
     * @throws IllegalArgumentException 类型缺失或字段格式非法
     */
    private EmgPlotCreateDto toCreateDto(JsonNode node) {
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException("条目不是 JSON 对象");
        }
        boolean feature = "Feature".equals(text(node, "type"));
        JsonNode props = feature && node.get("properties") != null && node.get("properties").isObject()
                ? node.get("properties") : node;
        String plotType = firstText(props, "plotType", "plot_type");
        if (plotType == null) {
            throw new IllegalArgumentException("缺少 plotType");
        }
        JsonNode geom = feature ? node.get("geometry") : firstNode(props, "geom", "geometry");
        if (geom == null || geom.isNull()) {
            throw new IllegalArgumentException("缺少 geom（或 feature.geometry）");
        }
        UUID plotId = parseUuid(firstText(props, "plotId", "plot_id"));
        Map<String, Object> style = parseStyle(firstNode(props, "style"));
        Long iconId = parseLong(firstNode(props, "iconId", "icon_id"), "iconId");
        Long textId = parseLong(firstNode(props, "textId", "text_id"), "textId");
        Long cardTplId = parseLong(firstNode(props, "cardTplId", "card_tpl_id"), "cardTplId");
        Integer zindex = parseInt(firstNode(props, "zindex"), "zindex");
        String permScope = firstText(props, "permScope", "perm_scope");
        return new EmgPlotCreateDto(plotId == null ? UUID.randomUUID() : plotId, plotType.trim(), geom, style,
                iconId, textId, zindex, permScope, cardTplId);
    }

    /**
     * 解析样式对象为 Map（保持未知字段）。
     *
     * @param styleNode 样式节点
     * @return Map；非对象返回 null
     */
    private Map<String, Object> parseStyle(JsonNode styleNode) {
        if (styleNode == null || !styleNode.isObject()) {
            return null;
        }
        Map<String, Object> style = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = styleNode.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            style.put(entry.getKey(), objectMapper.convertValue(entry.getValue(), Object.class));
        }
        return style;
    }

    /**
     * 读取第一个非空字符串字段。
     *
     * @param node   对象
     * @param names  候选字段名
     * @return 值；都缺失返回 null
     */
    private String firstText(JsonNode node, String... names) {
        for (String name : names) {
            String value = text(node, name);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    /**
     * 读取第一个非空节点字段。
     *
     * @param node  对象
     * @param names 候选字段名
     * @return 节点；都缺失返回 null
     */
    private JsonNode firstNode(JsonNode node, String... names) {
        for (String name : names) {
            JsonNode value = node.get(name);
            if (value != null && !value.isNull()) {
                return value;
            }
        }
        return null;
    }

    /**
     * 读取字符串字段。
     *
     * @param node  对象
     * @param field 字段名
     * @return 值；缺失或非字符串返回 null
     */
    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || !value.isTextual() ? null : value.asText();
    }

    /**
     * 解析 UUID。
     *
     * @param value 文本
     * @return UUID；空返回 null；格式错误抛 IllegalArgumentException
     */
    private UUID parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("plotId 不是合法 UUID：" + value);
        }
    }

    /**
     * 解析整数。
     *
     * @param node  节点
     * @param field 字段名
     * @return 整数；空返回 null；非法抛 IllegalArgumentException
     */
    private Integer parseInt(JsonNode node, String field) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isIntegralNumber() && node.canConvertToInt()) {
            return node.asInt();
        }
        if (node.isTextual()) {
            try {
                return Integer.parseInt(node.asText().trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(field + " 不是合法整数：" + node.asText());
            }
        }
        throw new IllegalArgumentException(field + " 不是合法整数");
    }

    /**
     * 解析长整数。
     *
     * @param node  节点
     * @param field 字段名
     * @return 长整数；空返回 null；非法抛 IllegalArgumentException
     */
    private Long parseLong(JsonNode node, String field) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isIntegralNumber() && node.canConvertToLong()) {
            return node.asLong();
        }
        if (node.isTextual()) {
            try {
                return Long.parseLong(node.asText().trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(field + " 不是合法整数：" + node.asText());
            }
        }
        throw new IllegalArgumentException(field + " 不是合法整数");
    }

    /**
     * 尽力提取 plotId 用于失败明细回填。
     *
     * @param node 节点
     * @return UUID；无法解析返回 null
     */
    private UUID plotIdOf(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        JsonNode props = node.get("properties") != null && node.get("properties").isObject()
                ? node.get("properties") : node;
        String value = firstText(props, "plotId", "plot_id");
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * 可继续校验的导入条目。
     *
     * <p>index 必须保留：结构层失败与几何层失败最终要合成一份 failedItems，
     * 若这里丢掉原始下标，几何失败的条目就只能报「第 N 个校验失败」，
     * 与文件里的真实行号对不上。</p>
     *
     * @param index 文件内原始下标，0 起
     * @param dto   创建入参
     *
     * @author 项目实施组
     */
    public record EmgPlotImportItem(int index, EmgPlotCreateDto dto) {
    }

    /**
     * 解析结果。
     *
     * @param items    可继续进入几何/权限校验的条目
     * @param failures 结构层失败明细（已带原始下标）
     *
     * @author 项目实施组
     */
    public record EmgPlotImportParseResult(List<EmgPlotImportItem> items,
                                           List<EmgPlotImportFailureVo> failures) {
    }
}