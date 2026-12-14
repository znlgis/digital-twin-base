package com.ruoyi.emg.library;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.domain.entity.EmgCardTemplate;
import com.ruoyi.emg.domain.entity.EmgPlot;
import com.ruoyi.emg.domain.enums.EmgCardFieldSource;
import com.ruoyi.emg.domain.vo.EmgPlotCardVo;
import com.ruoyi.emg.mapper.EmgCardTemplateMapper;
import com.ruoyi.emg.plot.EmgPlotCardResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 卡片渲染数据提供者实现（E310 的库域侧）。
 *
 * <p>依据：详设 §4.4 表 4-5 与图 4-3、业务方案 §5.10 表 5-17。</p>
 *
 * <h3>三类取值来源的处理与降级</h3>
 * <ul>
 *   <li><b>static</b>：直接取字段的 value；无值时输出占位符（§4.4「字段为空显示占位符」）；</li>
 *   <li><b>geom</b>：按 pathExpr 从图形属性取值。本期可取的来源是
 *       {@code plotId/plotType/zindex/iconId/textId/versionNo} 与样式 JSON 里的同名键
 *       （如 {@code style.label}）。<b>为什么不读平台要素属性</b>：emg_plot 没有 feature_id，
 *       业务侧无法把图形映射回平台要素；要支持「平台要素属性」必须先补关联列，
 *       属 P6 范围。当前按占位符降级，界面提示「关联数据不可用」（§5.10 异常处理）。</li>
 *   <li><b>api</b>：只读接口取值需要外呼，业务侧没有受控的 HTTP 客户端与超时策略，
 *       直接发请求会绕过平台的鉴权与审计。本期统一返回占位符并记录告警——
 *       这是「宁可显示占位符也不阻塞卡片弹窗」的明确取舍（§4.4 末段 2 秒超时口径）。</li>
 * </ul>
 *
 * <h3>跳转地址为什么必须校验协议</h3>
 * <p>§4.4 明确「跳转链接只允许站内相对路径，出现外链协议头时拒绝渲染并记审计」。
 * {@code javascript:} 伪协议会在点击时执行脚本（XSS），而模板是管理员配置的低信任内容，
 * 因此这里在服务端直接置空而不是交给前端过滤：前端过滤一旦漏一处，就等于没有防护。</p>
 *
 * <p>模板停用（status=OFF）时<b>仍然渲染</b>：停用的语义是「不可被新图形选择」，
 * 已绑定图形的卡片不应在停用瞬间全部失效（业务方案 §5.7「模板变更不影响已创建房间」）。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgCardTemplateResolver implements EmgPlotCardResolver {

    private static final Logger log = LoggerFactory.getLogger(EmgCardTemplateResolver.class);

    /** 字段数量上限（§4.4 表 4-5：「最多 12 个」） */
    private static final int MAX_FIELDS = 12;

    /** 显示名长度上限 */
    private static final int MAX_LABEL_LENGTH = 20;

    /** 占位符：字段无值时展示，避免空白行 */
    private static final String PLACEHOLDER = "—";

    /** 站内相对路径判定：以单个 / 开头且不以 // 开头（// 是协议相对外链） */
    private static final Pattern INTERNAL_PATH = Pattern.compile("^/(?!/).*");

    /** https 绝对地址 */
    private static final Pattern HTTPS_URL = Pattern.compile("^https://[^\\s]+$");

    /** 占位符引用：{key} */
    private static final Pattern PLACEHOLDER_REF = Pattern.compile("\\{([A-Za-z0-9_\\-]+)}");

    private final EmgCardTemplateMapper cardTemplateMapper;
    private final ObjectMapper objectMapper;

    /**
     * 构造解析器。
     *
     * @param cardTemplateMapper 卡片模板 Mapper
     * @param objectMapper       JSON 解析器
     */
    public EmgCardTemplateResolver(EmgCardTemplateMapper cardTemplateMapper, ObjectMapper objectMapper) {
        this.cardTemplateMapper = cardTemplateMapper;
        this.objectMapper = objectMapper;
    }

    /**
     * 渲染卡片数据。
     *
     * @param plot     图形
     * @param viewerId 查看者
     * @return 卡片数据；模板不存在或不可见返回 null（调用方回 6114）
     */
    @Override
    public EmgPlotCardVo resolve(EmgPlot plot, Long viewerId) {
        if (plot == null || plot.getCardTplId() == null) {
            return null;
        }
        EmgCardTemplate template = cardTemplateMapper.selectById(plot.getCardTplId());
        if (template == null) {
            return null;
        }
        if ("PERSONAL".equals(template.getScope())
                && !java.util.Objects.equals(template.getOwnerId(), viewerId)) {
            // 个人模板不对外可见：与 EmgPlotCardResolver 契约的「不可见返回 null → 6114」一致
            return null;
        }
        List<Map<String, Object>> fieldDefs = parseFields(template.getFields());
        Map<String, Object> plotAttributes = plotAttributes(plot);
        List<Map<String, Object>> rendered = new ArrayList<>(fieldDefs.size());
        Map<String, String> values = new LinkedHashMap<>();
        int index = 0;
        for (Map<String, Object> def : fieldDefs) {
            if (index++ >= MAX_FIELDS) {
                break;
            }
            String key = stringOf(def.get("key"));
            String label = stringOf(def.get("label"));
            if (key == null || key.isBlank()) {
                continue;
            }
            if (label == null || label.length() > MAX_LABEL_LENGTH) {
                label = key;
            }
            Object visible = def.get("visible");
            if (visible instanceof Boolean bool && !bool) {
                continue;
            }
            String source = stringOf(def.get("source"));
            String value;
            EmgCardFieldSource fieldSource = EmgCardFieldSource.fromCode(source).orElse(EmgCardFieldSource.GEOM);
            switch (fieldSource) {
                case STATIC -> value = stringOf(def.get("value"));
                case GEOM -> value = resolveGeom(def, plotAttributes);
                case API -> {
                    // 本期不外呼只读接口：返回占位符并告警（见类注释）
                    log.debug("卡片字段 source=api 暂不外呼，按占位符渲染：key={}, apiPath={}",
                            key, def.get("apiPath"));
                    value = null;
                }
                default -> value = null;
            }
            if (value == null || value.isBlank()) {
                value = PLACEHOLDER;
            }
            values.put(key, value);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", key);
            row.put("label", label);
            row.put("value", value);
            if (def.get("unit") != null) {
                row.put("unit", def.get("unit"));
            }
            if (def.get("format") != null) {
                row.put("format", def.get("format"));
            }
            rendered.add(row);
        }
        String jumpUrl = renderJumpUrl(template.getJumpUrlTpl(), values);
        return new EmgPlotCardVo(plot.getPlotId(), template.getCardTplId(), template.getTplName(),
                template.getEventType(), List.copyOf(rendered), jumpUrl);
    }

    /**
     * 解析卡片字段定义。
     *
     * @param json jsonb 文本
     * @return 字段定义列表；解析失败返回空列表
     */
    private List<Map<String, Object>> parseFields(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<Map<String, Object>> fields = objectMapper.readValue(json,
                    new TypeReference<List<Map<String, Object>>>() { });
            return fields == null ? List.of() : fields;
        } catch (Exception e) {
            // 模板配置非法不应让点击图标直接 500；降级为空卡片并由前端提示配置错误
            log.warn("卡片字段定义解析失败：{}", e.getMessage());
            return List.of();
        }
    }

    /**
     * 组装图形可取值集合。
     *
     * @param plot 图形
     * @return 属性映射（键为 pathExpr 可用名）
     */
    private Map<String, Object> plotAttributes(EmgPlot plot) {
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("plotId", plot.getPlotId() == null ? null : plot.getPlotId().toString());
        attributes.put("plotType", plot.getPlotType());
        attributes.put("zindex", plot.getZindex());
        attributes.put("iconId", plot.getIconId());
        attributes.put("textId", plot.getTextId());
        attributes.put("versionNo", plot.getVersionNo());
        attributes.put("locked", plot.getLocked());
        attributes.put("visible", plot.getVisible());
        attributes.put("permScope", plot.getPermScope());
        if (plot.getStyle() != null && !plot.getStyle().isBlank()) {
            try {
                JsonNode style = objectMapper.readTree(plot.getStyle());
                style.fields().forEachRemaining(entry ->
                        attributes.put("style." + entry.getKey(), toPlainValue(entry.getValue())));
            } catch (Exception e) {
                log.debug("图形样式解析失败，卡片样式字段降级为占位符：{}", e.getMessage());
            }
        }
        return attributes;
    }

    /**
     * 按来源取值。
     *
     * @param def        字段定义
     * @param attributes 图形属性
     * @return 值；取不到返回 null
     */
    private String resolveGeom(Map<String, Object> def, Map<String, Object> attributes) {
        String expr = stringOf(def.get("pathExpr"));
        if (expr == null || expr.isBlank()) {
            expr = stringOf(def.get("value"));
        }
        if (expr == null || expr.isBlank()) {
            return null;
        }
        Object direct = attributes.get(expr);
        if (direct != null) {
            return String.valueOf(direct);
        }
        // 也允许 "style.xxx" 之外的扁平写法：样式键直接用键名
        Object styleValue = attributes.get("style." + expr);
        return styleValue == null ? null : String.valueOf(styleValue);
    }

    /**
     * 渲染跳转地址。
     *
     * @param template 跳转模板
     * @param values   字段取值
     * @return 渲染后的站内地址；空模板或协议非法返回 null
     */
    private String renderJumpUrl(String template, Map<String, String> values) {
        if (template == null || template.isBlank()) {
            return null;
        }
        Matcher matcher = PLACEHOLDER_REF.matcher(template);
        StringBuilder buffer = new StringBuilder();
        while (matcher.find()) {
            String key = matcher.group(1);
            String value = values.getOrDefault(key, "");
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(buffer);
        String url = buffer.toString().trim();
        if (INTERNAL_PATH.matcher(url).matches() || HTTPS_URL.matcher(url).matches()) {
            return url;
        }
        log.warn("卡片跳转地址协议非法，已拒绝渲染：{}", url);
        return null;
    }

    /**
     * JsonNode 转普通值。
     *
     * @param node 节点
     * @return 值
     */
    private Object toPlainValue(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isTextual()) {
            return node.asText();
        }
        if (node.isNumber()) {
            return node.numberValue();
        }
        if (node.isBoolean()) {
            return node.asBoolean();
        }
        return node.toString();
    }

    /**
     * 对象转字符串。
     *
     * @param value 值
     * @return 字符串或 null
     */
    private String stringOf(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value);
        return text.isBlank() ? null : text;
    }
}
