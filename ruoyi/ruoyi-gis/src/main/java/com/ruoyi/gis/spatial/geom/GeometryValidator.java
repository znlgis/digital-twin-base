package com.ruoyi.gis.spatial.geom;

import com.ruoyi.gis.common.GisErrorCode;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.operation.valid.IsValidOp;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * 几何质量校验与修复（API-507 / 详细设计 §4.7 表 4-7）。
 *
 * <h3>八条规则，两级严重程度</h3>
 * <table>
 *   <tr><th>规则</th><th>级别</th><th>修复</th></tr>
 *   <tr><td>空几何</td><td>阻断</td><td>不入库，返回 2010</td></tr>
 *   <tr><td>坐标越界</td><td>阻断</td><td>不入库，返回 2010</td></tr>
 *   <tr><td>自相交面</td><td>警告</td><td>buffer(0) 修复</td></tr>
 *   <tr><td>环未闭合</td><td>警告</td><td>自动闭合首尾点</td></tr>
 *   <tr><td>重复点</td><td>警告</td><td>删除重复点</td></tr>
 *   <tr><td>零长度线</td><td>警告</td><td>删除该要素</td></tr>
 *   <tr><td>几何类型不符</td><td>阻断</td><td>转换失败</td></tr>
 *   <tr><td>坐标精度异常</td><td>警告</td><td>按 8 位小数归一</td></tr>
 * </table>
 *
 * <h3>设计要点</h3>
 * <ul>
 *   <li><b>阻断级只报告不修复</b>：空几何与越界坐标无法安全推断用户意图，
 *       自动"修"会把错误数据洗成看似合法的数据，比报错更危险；</li>
 *   <li><b>警告级自动修复并计数</b>：自相交、未闭合、重复点等有确定修法，
 *       记录 repaired 条数供前端提示"已自动修复 N 处"；</li>
 *   <li>修复顺序有讲究：先去重/闭合，再做 buffer(0)，
 *       否则未闭合的环直接 buffer(0) 可能产生意外结果。</li>
 * </ul>
 *
 * @author 项目实施组
 */
@Component
public class GeometryValidator {

    private static final Logger log = LoggerFactory.getLogger(GeometryValidator.class);

    /** 坐标越界判定：4490 下中国境内大致范围（§4.7） */
    private static final double MIN_LON = 73.0;
    private static final double MAX_LON = 136.0;
    private static final double MIN_LAT = 3.0;
    private static final double MAX_LAT = 54.0;

    /** 零长度线阈值（米，§4.7） */
    private static final double ZERO_LENGTH_THRESHOLD = 0.001;

    /** 坐标精度归一保留小数位（§4.7） */
    private static final int COORD_PRECISION = 8;

    /**
     * 单条校验问题。
     */
    public static class Issue {
        /** 规则名 */
        private String rule;
        /** 严重程度：BLOCKING / WARNING */
        private String level;
        /** 说明 */
        private String message;
        /** 要素索引 */
        private int index;
        /** 是否已自动修复 */
        private boolean repaired;
        /** 错误码（阻断级才有） */
        private Integer code;

        public static Issue blocking(String rule, int index, Integer code, String message) {
            Issue i = new Issue();
            i.rule = rule;
            i.level = "BLOCKING";
            i.index = index;
            i.code = code;
            i.message = message;
            return i;
        }

        public static Issue warning(String rule, int index, String message, boolean repaired) {
            Issue i = new Issue();
            i.rule = rule;
            i.level = "WARNING";
            i.index = index;
            i.message = message;
            i.repaired = repaired;
            return i;
        }

        public String getRule() { return rule; }
        public String getLevel() { return level; }
        public String getMessage() { return message; }
        public int getIndex() { return index; }
        public boolean isRepaired() { return repaired; }
        public Integer getCode() { return code; }
    }

    /**
     * 校验结果。
     */
    public static class ValidationResult {
        private int total;
        private int blockingCount;
        private int warningCount;
        private int repairedCount;
        private int removedCount;
        private List<Issue> issues = new ArrayList<>();

        public void addIssue(Issue i) {
            issues.add(i);
            if ("BLOCKING".equals(i.getLevel())) {
                blockingCount++;
            } else {
                warningCount++;
                if (i.isRepaired()) repairedCount++;
            }
        }

        public boolean isPassed() { return blockingCount == 0; }
        public int getTotal() { return total; }
        public void setTotal(int total) { this.total = total; }
        public int getBlockingCount() { return blockingCount; }
        public int getWarningCount() { return warningCount; }
        public int getRepairedCount() { return repairedCount; }
        public int getRemovedCount() { return removedCount; }
        public void setRemovedCount(int removedCount) { this.removedCount = removedCount; }
        public List<Issue> getIssues() { return issues; }
    }

    /**
     * 校验并修复单个几何。
     *
     * @param geom          几何（可能被就地替换）
     * @param declaredType  图层声明的几何类型（可为空，为空则不校验类型一致性）
     * @param index         要素索引
     * @param result        结果累计
     * @return 修复后的几何；返回 null 表示该要素应被删除
     */
    public Geometry validateOne(Geometry geom, String declaredType, int index, ValidationResult result) {
        // 规则 1：空几何（阻断，不可修复）
        if (geom == null || geom.isEmpty()) {
            result.addIssue(Issue.blocking("EMPTY_GEOMETRY", index,
                    GisErrorCode.GEOMETRY_EMPTY_OR_OUT_OF_BOUNDS.getCode(), "几何为空"));
            return null;
        }

        // 规则 2：坐标越界（阻断，不可修复）
        if (isOutOfBound(geom)) {
            result.addIssue(Issue.blocking("OUT_OF_BOUNDS", index,
                    GisErrorCode.GEOMETRY_EMPTY_OR_OUT_OF_BOUNDS.getCode(),
                    "坐标超出中国境内范围"));
            return null;
        }

        // 规则 7：几何类型不符（阻断）
        if (declaredType != null && !declaredType.isBlank()
                && !typeMatches(geom, declaredType)) {
            result.addIssue(Issue.blocking("TYPE_MISMATCH", index,
                    GisErrorCode.GEOMETRY_VALIDATE_FAILED.getCode(),
                    "几何类型 " + geom.getGeometryType() + " 与图层声明 " + declaredType + " 不一致"));
            return null;
        }

        Geometry current = geom;

        // 规则 6：零长度线（警告，删除该要素）
        if (isZeroLengthLine(current)) {
            result.addIssue(Issue.warning("ZERO_LENGTH_LINE", index, "线长度小于 0.001 米，已删除", true));
            result.setRemovedCount(result.getRemovedCount() + 1);
            return null;
        }

        // 规则 5：重复点（警告，删除重复点）
        // 必须放在 buffer(0) 之前：未闭合/重复点的环直接 buffer 可能产生意外结果
        if (hasDuplicatePoints(current)) {
            current = removeDuplicatePoints(current);
            result.addIssue(Issue.warning("DUPLICATE_POINT", index, "存在连续重复顶点，已删除", true));
        }

        // 规则 4：环未闭合（警告，自动闭合）
        if (hasUnclosedRing(current)) {
            current = closeRings(current);
            result.addIssue(Issue.warning("UNCLOSED_RING", index, "面环未闭合，已自动闭合", true));
        }

        // 规则 3：自相交面（警告，buffer(0) 修复）
        if (current instanceof Polygon && !current.isValid()) {
            try {
                Geometry fixed = current.buffer(0);
                if (fixed != null && !fixed.isEmpty() && fixed.isValid()) {
                    current = fixed;
                    result.addIssue(Issue.warning("SELF_INTERSECTION", index,
                            "面存在自相交，已用 buffer(0) 修复", true));
                } else {
                    // 修复失败仍记录，但不改动原几何（宁可留问题也不放大问题）
                    result.addIssue(Issue.warning("SELF_INTERSECTION", index,
                            "面存在自相交且自动修复失败，需人工处理", false));
                }
            } catch (RuntimeException e) {
                result.addIssue(Issue.warning("SELF_INTERSECTION", index,
                        "面存在自相交且修复异常：" + e.getMessage(), false));
            }
        }

        // 规则 8：坐标精度异常（警告，按 8 位小数归一）
        if (hasExcessPrecision(current)) {
            current = normalizePrecision(current);
            result.addIssue(Issue.warning("EXCESS_PRECISION", index,
                    "坐标小数位超过 " + COORD_PRECISION + " 位，已归一", true));
        }

        return current;
    }

    /**
     * 批量校验图层几何。
     *
     * @param geometries   几何列表（可能被就地修复）
     * @param declaredType 图层声明的几何类型
     * @return 校验结果
     */
    public ValidationResult validate(List<Geometry> geometries, String declaredType) {
        ValidationResult result = new ValidationResult();
        result.setTotal(geometries == null ? 0 : geometries.size());
        if (geometries == null) {
            return result;
        }
        for (int i = 0; i < geometries.size(); i++) {
            Geometry fixed = validateOne(geometries.get(i), declaredType, i, result);
            if (fixed != geometries.get(i)) {
                geometries.set(i, fixed);
            }
        }
        log.info("几何校验完成：共 {} 条，阻断 {}，警告 {}（修复 {}，删除 {}）",
                result.getTotal(), result.getBlockingCount(), result.getWarningCount(),
                result.getRepairedCount(), result.getRemovedCount());
        return result;
    }

    /* ---------------------------------------------------------- 规则实现 */

    /**
     * 规则 2：坐标是否越界。
     *
     * @param geom 几何
     * @return true 表示越界
     */
    boolean isOutOfBound(Geometry geom) {
        Coordinate[] coords = geom.getCoordinates();
        for (Coordinate c : coords) {
            if (Double.isNaN(c.x) || Double.isNaN(c.y)) return true;
            if (c.x < MIN_LON || c.x > MAX_LON || c.y < MIN_LAT || c.y > MAX_LAT) {
                return true;
            }
        }
        return false;
    }

    /**
     * 规则 7：几何类型是否与声明一致。
     *
     * <p>容许多重几何与单体几何互通（MULTIPOLYGON 视为 POLYGON）。</p>
     *
     * @param geom         几何
     * @param declaredType 声明类型
     * @return true 表示一致
     */
    boolean typeMatches(Geometry geom, String declaredType) {
        String actual = geom.getGeometryType().toUpperCase(java.util.Locale.ROOT);
        String declared = declaredType.toUpperCase(java.util.Locale.ROOT);
        if (actual.equals(declared)) return true;
        // 多重几何 <-> 单体几何
        return actual.replace("MULTI", "").equals(declared.replace("MULTI", ""));
    }

    /**
     * 规则 6：是否零长度线。
     *
     * @param geom 几何
     * @return true 表示零长度
     */
    boolean isZeroLengthLine(Geometry geom) {
        if (!(geom instanceof LineString)) return false;
        return geom.getLength() < ZERO_LENGTH_THRESHOLD;
    }

    /**
     * 规则 5：是否有连续重复点。
     *
     * @param geom 几何
     * @return true 表示有
     */
    boolean hasDuplicatePoints(Geometry geom) {
        for (Coordinate[] ring : allRings(geom)) {
            for (int i = 1; i < ring.length; i++) {
                if (ring[i].equals2D(ring[i - 1])) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 规则 5 修复：删除连续重复点。
     *
     * @param geom 几何
     * @return 修复后几何
     */
    Geometry removeDuplicatePoints(Geometry geom) {
        if (geom instanceof Point) return geom;
        try {
            // JTS 没有直接的"去重"API，用 buffer(0) 对线无效，故手工重建
            return rebuildWithoutDuplicates(geom);
        } catch (RuntimeException e) {
            log.warn("删除重复点失败，保留原几何：{}", e.getMessage());
            return geom;
        }
    }

    /**
     * 重建几何并去掉连续重复点。
     *
     * @param geom 几何
     * @return 新几何
     */
    private Geometry rebuildWithoutDuplicates(Geometry geom) {
        if (geom instanceof LineString ls) {
            Coordinate[] cs = dedupe(ls.getCoordinates());
            if (cs.length < 2) return geom;
            return geom.getFactory().createLineString(cs);
        }
        if (geom instanceof Polygon p) {
            var shell = dedupe(p.getExteriorRing().getCoordinates());
            if (shell.length < 4) return geom;
            List<org.locationtech.jts.geom.LinearRing> holes = new ArrayList<>();
            for (int i = 0; i < p.getNumInteriorRing(); i++) {
                Coordinate[] h = dedupe(p.getInteriorRingN(i).getCoordinates());
                if (h.length >= 4) {
                    holes.add(geom.getFactory().createLinearRing(h));
                }
            }
            return geom.getFactory().createPolygon(
                    geom.getFactory().createLinearRing(shell),
                    holes.toArray(new org.locationtech.jts.geom.LinearRing[0]));
        }
        return geom;
    }

    /**
     * 去重坐标数组（保留首个与末个，即使相同）。
     *
     * @param cs 坐标数组
     * @return 去重后数组
     */
    private Coordinate[] dedupe(Coordinate[] cs) {
        if (cs.length <= 1) return cs;
        List<Coordinate> out = new ArrayList<>(cs.length);
        out.add(cs[0]);
        for (int i = 1; i < cs.length; i++) {
            if (!cs[i].equals2D(out.get(out.size() - 1))) {
                out.add(cs[i]);
            }
        }
        return out.toArray(new Coordinate[0]);
    }

    /**
     * 规则 4：是否有未闭合环。
     *
     * @param geom 几何
     * @return true 表示有
     */
    boolean hasUnclosedRing(Geometry geom) {
        if (!(geom instanceof Polygon)) return false;
        if (!isClosed(((Polygon) geom).getExteriorRing())) return true;
        for (int i = 0; i < ((Polygon) geom).getNumInteriorRing(); i++) {
            if (!isClosed(((Polygon) geom).getInteriorRingN(i))) return true;
        }
        return false;
    }

    /**
     * 判断环是否闭合。
     *
     * @param ring 环
     * @return true 表示闭合
     */
    private boolean isClosed(LineString ring) {
        Coordinate[] cs = ring.getCoordinates();
        return cs.length >= 2 && cs[0].equals2D(cs[cs.length - 1]);
    }

    /**
     * 规则 4 修复：自动闭合环。
     *
     * @param geom 几何
     * @return 修复后几何
     */
    Geometry closeRings(Geometry geom) {
        if (!(geom instanceof Polygon p)) return geom;
        var f = geom.getFactory();
        Coordinate[] shell = closeRing(p.getExteriorRing().getCoordinates());
        if (shell == null) return geom;
        List<org.locationtech.jts.geom.LinearRing> holes = new ArrayList<>();
        for (int i = 0; i < p.getNumInteriorRing(); i++) {
            Coordinate[] h = closeRing(p.getInteriorRingN(i).getCoordinates());
            if (h != null) holes.add(f.createLinearRing(h));
        }
        return f.createPolygon(f.createLinearRing(shell),
                holes.toArray(new org.locationtech.jts.geom.LinearRing[0]));
    }

    /**
     * 闭合单个环（首尾不同则追加首点）。
     *
     * @param cs 坐标
     * @return 闭合后坐标；不足 3 点返回 null
     */
    private Coordinate[] closeRing(Coordinate[] cs) {
        if (cs.length < 3) return null;
        if (cs[0].equals2D(cs[cs.length - 1])) return cs;
        Coordinate[] out = new Coordinate[cs.length + 1];
        System.arraycopy(cs, 0, out, 0, cs.length);
        out[cs.length] = cs[0].copy();
        return out;
    }

    /**
     * 规则 8：坐标小数位是否超过 8 位。
     *
     * @param geom 几何
     * @return true 表示超精度
     */
    boolean hasExcessPrecision(Geometry geom) {
        for (Coordinate c : geom.getCoordinates()) {
            if (decimalPlaces(c.x) > COORD_PRECISION || decimalPlaces(c.y) > COORD_PRECISION) {
                return true;
            }
        }
        return false;
    }

    /**
     * 计算小数位数。
     *
     * @param v 值
     * @return 小数位数
     */
    private int decimalPlaces(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return 0;
        String s = BigDecimal.valueOf(v).stripTrailingZeros().toPlainString();
        int dot = s.indexOf('.');
        return dot < 0 ? 0 : s.length() - dot - 1;
    }

    /**
     * 规则 8 修复：坐标归一化到 8 位小数。
     *
     * @param geom 几何
     * @return 归一后几何
     */
    Geometry normalizePrecision(Geometry geom) {
        Geometry copy = geom.copy();
        for (Coordinate c : copy.getCoordinates()) {
            c.x = round(c.x);
            c.y = round(c.y);
        }
        copy.geometryChanged();
        return copy;
    }

    /**
     * 四舍五入到 8 位小数。
     *
     * @param v 值
     * @return 归一后值
     */
    private double round(double v) {
        return BigDecimal.valueOf(v)
                .setScale(COORD_PRECISION, RoundingMode.HALF_UP)
                .doubleValue();
    }

    /**
     * 取出几何的所有环（线视为单环）。
     *
     * @param geom 几何
     * @return 环坐标数组列表
     */
    private List<Coordinate[]> allRings(Geometry geom) {
        List<Coordinate[]> out = new ArrayList<>();
        if (geom instanceof LineString ls) {
            out.add(ls.getCoordinates());
        } else if (geom instanceof Polygon p) {
            out.add(p.getExteriorRing().getCoordinates());
            for (int i = 0; i < p.getNumInteriorRing(); i++) {
                out.add(p.getInteriorRingN(i).getCoordinates());
            }
        } else if (geom instanceof org.locationtech.jts.geom.MultiPolygon mp) {
            for (int i = 0; i < mp.getNumGeometries(); i++) {
                out.addAll(allRings(mp.getGeometryN(i)));
            }
        } else if (geom instanceof org.locationtech.jts.geom.MultiLineString ml) {
            for (int i = 0; i < ml.getNumGeometries(); i++) {
                out.addAll(allRings(ml.getGeometryN(i)));
            }
        }
        return out;
    }
}
