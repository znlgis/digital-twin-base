package com.ruoyi.gis.three;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * IFC 楼层解析（WBS-P204 / §8.7 步骤 3—4）。
 *
 * <h3>为什么可以不用 ifcopenshell</h3>
 * IFC 是明确的文本格式（ISO-10303-21 STEP 物理文件），实体以行为单位：
 * <pre>
 *   #123 = IFCBUILDINGSTOREY('2O2Fr$t4X7Zf8NOew3FLOH',#5,'F1',$,.ELEMENT.,0.);
 *   #124 = IFCBUILDINGSTOREY('1a2b...',#5,'F2',$,.ELEMENT.,4.2);
 * </pre>
 * 楼层列表只需提取 {@code IfcBuildingStorey} 实体的 <b>GlobalId / Name / Elevation</b>
 * 三个字段，用行级正则即可可靠解析——不必为这一个需求引入几百 MB 的 ifcopenshell
 * 及其 JNI 依赖。几何转换（转 glTF）仍需外部转换器，但那与楼层解析是两件事。
 *
 * <h3>异常分支（表 8-12）</h3>
 * <ul>
 *   <li>3a IFC 版本不受支持或文件损坏 → 2001</li>
 *   <li>3b 无 IfcBuildingStorey → 跳过楼层列表，标记 floors 为空，<b>仍可加载</b></li>
 *   <li>4a 构件数超过 50 万 → 降低属性抽取精度（仅 GlobalId 与类型）</li>
 * </ul>
 *
 * @author 项目实施组
 */
@Component
public class IfcFloorParser {

    private static final Logger log = LoggerFactory.getLogger(IfcFloorParser.class);

    /** IFC 文件头标识（ISO-10303-21） */
    public static final String IFC_HEADER = "ISO-10303-21";

    /** 构件数超过该值时降低属性抽取精度（表 8-12 分支 4a） */
    public static final int MAX_COMPONENTS_FULL = 500_000;

    /**
     * 匹配 IfcBuildingStorey 实体行，捕获 <b>括号内的完整参数串</b>。
     *
     * <h3>为什么取参数串而不是固定位置正则</h3>
     * IFC 的 IfcBuildingStorey 参数个数与位置<b>随版本与可选属性而变化</b>：
     * <pre>
     *   IFC2x3：GlobalId, OwnerHistory, Name, Description, ObjectType,
     *           ObjectPlacement, Representation, CompositionType, Elevation
     *   IFC4  ：同上，但 LongName 插在 CompositionType 之前
     * </pre>
     * 早期实现用固定位置正则匹配，结果把 {@code CompositionType}（如 {@code .ELEMENT.}）
     * 当成了 Elevation，导致<b>所有楼层高程都解析为 0</b>、楼层排序全错（实测踩到）。
     *
     * <p>改为捕获整个参数串后按逗号切分，再按语义取值：</p>
     * <ul>
     *   <li>GlobalId = 第 1 个参数</li>
     *   <li>Name = 第 3 个参数</li>
     *   <li>Elevation = <b>最后一个能解析为数字的参数</b>（版本无关）</li>
     * </ul>
     */
    private static final Pattern STOREY_PATTERN = Pattern.compile(
            "#(\\d+)\\s*=\\s*IFCBUILDINGSTOREY\\s*\\(([^;]*)\\)\\s*;",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /** 匹配任意 IFC 实体（用于统计构件数） */
    private static final Pattern ENTITY_PATTERN = Pattern.compile(
            "^\\s*#\\d+\\s*=\\s*(IFC[A-Z0-9]+)\\s*\\(",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);

    /**
     * 解析结果。
     */
    public static class IfcParseResult {
        /** 楼层列表（按高程升序） */
        private List<Map<String, Object>> floors = new ArrayList<>();
        /** 构件实体总数 */
        private int entityCount;
        /** 是否需要降低属性抽取精度（表 8-12 分支 4a） */
        private boolean reducedPrecision;
        /** IFC 版本（从 FILE_DESCRIPTION 或 FILE_SCHEMA 提取） */
        private String schema;

        public List<Map<String, Object>> getFloors() { return floors; }
        public void setFloors(List<Map<String, Object>> floors) { this.floors = floors; }
        public int getEntityCount() { return entityCount; }
        public void setEntityCount(int entityCount) { this.entityCount = entityCount; }
        public boolean isReducedPrecision() { return reducedPrecision; }
        public void setReducedPrecision(boolean reducedPrecision) { this.reducedPrecision = reducedPrecision; }
        public String getSchema() { return schema; }
        public void setSchema(String schema) { this.schema = schema; }
    }

    /**
     * 解析 IFC 文件的楼层与构件统计。
     *
     * @param ifcPath IFC 路径
     * @return 解析结果
     */
    public IfcParseResult parse(Path ifcPath) {
        if (ifcPath == null || !Files.exists(ifcPath)) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "IFC 文件不存在：" + ifcPath);
        }
        String content;
        try {
            content = Files.readString(ifcPath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            // 有些 IFC 是 ISO-8859-1 编码
            try {
                content = Files.readString(ifcPath, StandardCharsets.ISO_8859_1);
            } catch (IOException e2) {
                throw new GisBizException(GisErrorCode.SPATIAL_PARSE_FAILED,
                        "IFC 文件读取失败：" + e2.getMessage(), e2);
            }
        }

        // 分支 3a：文件头校验
        if (!content.startsWith(IFC_HEADER) && !content.contains(IFC_HEADER)) {
            throw new GisBizException(GisErrorCode.SPATIAL_PARSE_FAILED,
                    "不是合法的 IFC 文件（缺少 " + IFC_HEADER + " 标识）");
        }

        IfcParseResult result = new IfcParseResult();
        result.setSchema(extractSchema(content));

        // 楼层解析（分支 3b：无楼层时返回空列表，不报错）
        List<Map<String, Object>> floors = new ArrayList<>();
        Matcher m = STOREY_PATTERN.matcher(content);
        while (m.find()) {
            int expressId = Integer.parseInt(m.group(1));
            List<String> params = splitIfcParams(m.group(2));
            if (params.isEmpty()) {
                continue;
            }
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("expressId", expressId);
            f.put("globalId", unquote(params.get(0)));
            f.put("name", params.size() > 2 ? unquote(params.get(2)) : null);
            f.put("elevation", lastNumeric(params));
            floors.add(f);
        }
        // 按高程升序（前端楼层显隐控件按此顺序展示）
        floors.sort(java.util.Comparator.comparingDouble(
                f -> ((Number) f.getOrDefault("elevation", 0.0)).doubleValue()));
        result.setFloors(floors);

        // 构件统计（分支 4a）
        Matcher em = ENTITY_PATTERN.matcher(content);
        int count = 0;
        while (em.find()) {
            count++;
        }
        result.setEntityCount(count);
        result.setReducedPrecision(count > MAX_COMPONENTS_FULL);

        log.info("IFC 解析完成：schema={}，{} 个楼层，{} 个实体{}",
                result.getSchema(), floors.size(), count,
                result.isReducedPrecision() ? "（构件超 50 万，降低属性抽取精度）" : "");
        return result;
    }

    /**
     * 按顶层逗号切分 IFC 参数串。
     *
     * <p>必须识别引号与嵌套括号，否则 {@code 'A,B'} 这类含逗号的名字会被切断。</p>
     *
     * @param raw 括号内参数串
     * @return 参数列表（保留引号）
     */
    List<String> splitIfcParams(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        StringBuilder cur = new StringBuilder();
        int depth = 0;
        boolean inQuote = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\'') {
                inQuote = !inQuote;
                cur.append(c);
                continue;
            }
            if (!inQuote) {
                if (c == '(') depth++;
                else if (c == ')') depth--;
                else if (c == ',' && depth == 0) {
                    out.add(cur.toString().trim());
                    cur.setLength(0);
                    continue;
                }
            }
            cur.append(c);
        }
        if (cur.length() > 0) {
            out.add(cur.toString().trim());
        }
        return out;
    }

    /**
     * 去掉 IFC 字符串参数的单引号，并解码 STEP 的字符串转义。
     *
     * <p><b>为什么必须解码转义</b>：IFC（ISO-10303-21）的非 ASCII 文本不是直接写 UTF-8，
     * 而是编码成 {@code \X2\4E00\X0\}（UTF-16 十六进制）或 {@code \X\E4\X0\}
     * （单字节）这类形式。只去引号的话，中文楼层名会原样变成
     * {@code \X2\4E005C42\X0\}，前端楼层控件里显示的就是这串乱码。</p>
     *
     * <p>这个坑是联调时用 {@code ifcopenshell} 生成真实 IFC 才暴露的：
     * 手写的测试样本直接写中文，反而不经过转义，单测一直是绿的。</p>
     *
     * @param s 参数
     * @return 去引号并解码后的值；非字符串返回原值
     */
    String unquote(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.length() >= 2 && t.startsWith("'") && t.endsWith("'")) {
            t = t.substring(1, t.length() - 1);
        }
        return decodeStepString(t);
    }

    /**
     * 解码 IFC STEP 字符串转义。
     *
     * <p>支持 {@code \X2\hhhh...\X0\}（UTF-16BE 十六进制序列）与
     * {@code \X\hh\X0\}（单字节），以及 {@code ''} 转义的单引号。
     * 其它形式（{@code \S\}、{@code \P?\}）本期不涉及中文场景，原样保留。</p>
     *
     * @param s 已去引号的字符串
     * @return 解码结果
     */
    String decodeStepString(String s) {
        if (s == null || s.indexOf('\\') < 0) {
            return s;
        }
        StringBuilder out = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            // X2 ... X0 —— UTF-16BE 十六进制
            if (s.startsWith("\\X2\\", i)) {
                int end = s.indexOf("\\X0\\", i + 4);
                if (end < 0) {
                    out.append(s, i, s.length());
                    break;
                }
                String hex = s.substring(i + 4, end);
                for (int k = 0; k + 4 <= hex.length(); k += 4) {
                    out.append((char) Integer.parseInt(hex.substring(k, k + 4), 16));
                }
                i = end + 4;
                continue;
            }
            // XhhX0 —— 单字节十六进制
            if (s.startsWith("\\X\\", i)) {
                int end = s.indexOf("\\X0\\", i + 3);
                if (end < 0) {
                    out.append(s, i, s.length());
                    break;
                }
                String hex = s.substring(i + 3, end);
                for (int k = 0; k + 2 <= hex.length(); k += 2) {
                    out.append((char) Integer.parseInt(hex.substring(k, k + 2), 16));
                }
                i = end + 4;
                continue;
            }
            out.append(s.charAt(i));
            i++;
        }
        return out.toString().replace("''", "'");
    }

    /**
     * 取最后一个能解析为数字的参数（Elevation 在 IFC 各版本中总位于末尾附近）。
     *
     * @param params 参数列表
     * @return 高程；无数字返回 0
     */
    double lastNumeric(List<String> params) {
        for (int i = params.size() - 1; i >= 0; i--) {
            String p = params.get(i).trim();
            // 跳过枚举（.ELEMENT.）、空值（$）、字符串
            if (p.isEmpty() || p.startsWith(".") || p.startsWith("'") || "$".equals(p)) {
                continue;
            }
            try {
                return Double.parseDouble(p);
            } catch (NumberFormatException ignored) {
                // 继续向前找
            }
        }
        return 0;
    }

    /**
     * 提取 IFC schema 版本（IFC2X3 / IFC4 / IFC4X3）。
     *
     * @param content 文件内容
     * @return schema 名或 null
     */
    String extractSchema(String content) {
        Matcher m = Pattern.compile("FILE_SCHEMA\\s*\\(\\s*\\(\\s*'([^']+)'",
                Pattern.CASE_INSENSITIVE).matcher(content);
        return m.find() ? m.group(1) : null;
    }
}