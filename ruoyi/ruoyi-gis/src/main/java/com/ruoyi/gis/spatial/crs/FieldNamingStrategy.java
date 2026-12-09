package com.ruoyi.gis.spatial.crs;

import com.ruoyi.gis.spatial.model.Envelope;
import com.ruoyi.gis.spatial.model.FieldDef;
import com.ruoyi.gis.spatial.model.SpatialFeature;
import com.ruoyi.gis.spatial.model.SpatialLayer;
import org.locationtech.jts.geom.Coordinate;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

/**
 * 四级策略：字段与命名线索（置信度 LOW）。
 *
 * <p>依据：详细设计 §4.5 表 4-4 四级 + 表 4-5 候选特征表。</p>
 *
 * <h3>判定规则</h3>
 * <ul>
 *   <li>字段含 X/Y 且值为 6—7 位整数 → 高斯 3 度带（带带号时进一步确定带号）；</li>
 *   <li>字段名或图层名含 3857 / web / mercator → 3857。</li>
 * </ul>
 *
 * <p>置信度 LOW，<b>只用于缩小候选范围，不作为自动入库依据</b>。</p>
 *
 * @author 项目实施组
 */
@Component
@Order(4)
public class FieldNamingStrategy implements CrsStrategy {

    @Override
    public String name() {
        return "FIELD_NAMING";
    }

    @Override
    public CrsInferenceResult tryInfer(SpatialLayer layer, String prjWkt) {
        if (layer == null) {
            return null;
        }
        // 1) 命名线索：图层名/字段名含 3857、web、mercator
        String layerName = layer.getLayerName() == null ? "" : layer.getLayerName().toLowerCase(Locale.ROOT);
        boolean nameHints3857 = layerName.contains("3857")
                || layerName.contains("web")
                || layerName.contains("mercator");
        if (nameHints3857) {
            return CrsInferenceResult.confirmed("FIELD_NAMING", CrsConfidence.LOW, 3857,
                    "图层名含 3857/web/mercator 线索，判为 Web 墨卡托（低置信度，需确认）");
        }

        // 2) 字段线索：存在 x/y 字段且值为 6—7 位 → 高斯投影
        if (hasXyFields(layer)) {
            int band = guessBandFromXyFields(layer);
            Integer epsg = band > 0 ? CoordinateRangeStrategy.epsgOfBand(band) : null;
            if (epsg != null) {
                return CrsInferenceResult.confirmed("FIELD_NAMING", CrsConfidence.LOW, epsg,
                        "存在 X/Y 字段且值为 6—7 位整数、带号 " + band
                                + "，判为高斯 3 度带 EPSG:" + epsg + "（低置信度，需确认）");
            }
            // 无带号信息：无法确定具体带，返回 null 交由兜底候选
        }
        return null;
    }

    /**
     * 是否包含 x/y 命名风格的字段。
     *
     * @param layer 图层
     * @return true 表示存在
     */
    private boolean hasXyFields(SpatialLayer layer) {
        List<FieldDef> fields = layer.getFields();
        if (fields == null) {
            return false;
        }
        boolean hasX = false;
        boolean hasY = false;
        for (FieldDef f : fields) {
            String n = f.getName() == null ? "" : f.getName().toLowerCase(Locale.ROOT);
            if (n.equals("x") || n.endsWith("_x") || n.equals("lon") || n.equals("lng")) {
                hasX = true;
            }
            if (n.equals("y") || n.endsWith("_y") || n.equals("lat")) {
                hasY = true;
            }
        }
        return hasX && hasY;
    }

    /**
     * 从 x/y 字段的首条记录推断高斯带号。
     *
     * @param layer 图层
     * @return 带号；无法推断返回 -1
     */
    private int guessBandFromXyFields(SpatialLayer layer) {
        List<SpatialFeature> features = layer.getFeatures();
        if (features == null || features.isEmpty()) {
            return -1;
        }
        // 优先用属性中的 x/y；没有则用几何坐标
        SpatialFeature first = features.get(0);
        Double x = asDouble(first.getProperties() == null ? null : first.getProperties().get("x"));
        Double y = asDouble(first.getProperties() == null ? null : first.getProperties().get("y"));
        if (x == null || y == null) {
            var geom = first.getGeometry();
            if (geom == null || geom.isEmpty()) {
                return -1;
            }
            Coordinate c = geom.getCoordinate();
            x = c.x;
            y = c.y;
        }
        long xi = (long) Math.abs(x);
        if (xi >= 25_000_000L && xi <= 45_999_999L) {
            int band = (int) (xi / 1_000_000L);
            return (band >= 25 && band <= 45) ? band : -1;
        }
        return -1;
    }

    /**
     * 对象转 double。
     *
     * @param v 值
     * @return double 值，无法转换返回 null
     */
    private Double asDouble(Object v) {
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        if (v instanceof String s) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}
