package com.ruoyi.gis.spatial.crs;

import com.ruoyi.gis.spatial.model.Envelope;
import com.ruoyi.gis.spatial.model.SpatialLayer;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 三级策略：坐标范围推断（置信度 MEDIUM）。
 *
 * <p>依据：详细设计 §4.5 表 4-4 三级 + 表 4-5 候选特征表。</p>
 *
 * <h3>判定规则</h3>
 * <ul>
 *   <li><b>经纬度</b>：经度落在 73—136、纬度落在 3—54（中国国境范围）
 *       → 候选 4490 / 4326（无法区分，因两者均为地理坐标且差异厘米级）；
 *       此时返回 4490（政务数据交换的主流口径），但置信度只给 MEDIUM，
 *       <b>必须用户确认</b>；</li>
 *   <li><b>Web 墨卡托</b>：X 在 1.2e7—1.4e7、Y 在 2.5e6—5.6e6 → 3857；</li>
 *   <li><b>高斯投影</b>：X 为 6—7 位、Y 为 7 位且带号 25—45 → 3 度带；</li>
 *   <li>其它：不判定。</li>
 * </ul>
 *
 * @author 项目实施组
 */
@Component
@Order(3)
public class CoordinateRangeStrategy implements CrsStrategy {

    /** 中国国境经度范围 */
    private static final double CN_MIN_LON = 73;
    private static final double CN_MAX_LON = 136;
    /** 中国国境纬度范围 */
    private static final double CN_MIN_LAT = 3;
    private static final double CN_MAX_LAT = 54;

    /** Web 墨卡托 X 范围（约对应经度 108°—126°） */
    private static final double MERC_MIN_X = 1.2e7;
    private static final double MERC_MAX_X = 1.4e7;
    /** Web 墨卡托 Y 范围（约对应纬度 22°—45°） */
    private static final double MERC_MIN_Y = 2.5e6;
    private static final double MERC_MAX_Y = 5.6e6;

    @Override
    public String name() {
        return "COORD_RANGE";
    }

    @Override
    public CrsInferenceResult tryInfer(SpatialLayer layer, String prjWkt) {
        Envelope bbox = layer == null ? null : layer.getBbox();
        if (bbox == null || bbox.isEmpty()) {
            return null;
        }
        double minX = bbox.getMinX();
        double maxX = bbox.getMaxX();
        double minY = bbox.getMinY();
        double maxY = bbox.getMaxY();

        // 1) 经纬度范围：中国国境内
        if (minX >= CN_MIN_LON && maxX <= CN_MAX_LON && minY >= CN_MIN_LAT && maxY <= CN_MAX_LAT) {
            return CrsInferenceResult.confirmed("COORD_RANGE", CrsConfidence.MEDIUM, 4490,
                    String.format("经纬度范围 [%.4f,%.4f]-[%.4f,%.4f] 落在中国境内，"
                            + "判为地理坐标（4490/4326 无法区分，按政务交换口径取 4490，需确认）",
                            minX, minY, maxX, maxY));
        }

        // 2) Web 墨卡托
        if (minX >= MERC_MIN_X && maxX <= MERC_MAX_X && minY >= MERC_MIN_Y && maxY <= MERC_MAX_Y) {
            return CrsInferenceResult.confirmed("COORD_RANGE", CrsConfidence.MEDIUM, 3857,
                    String.format("坐标 X∈[%.0f,%.0f] Y∈[%.0f,%.0f] 落在 Web 墨卡托特征区间，判为 3857",
                            minX, maxX, minY, maxY));
        }

        // 3) 高斯 3 度带：X 为 6—7 位域内、Y 为 7 位且带号 25—45
        Integer gaussCode = tryGauss3Degree(minX, minY);
        if (gaussCode != null) {
            return CrsInferenceResult.confirmed("COORD_RANGE", CrsConfidence.MEDIUM, gaussCode,
                    String.format("坐标 (%.1f, %.1f) 符合高斯 3 度带特征（带号 %d），"
                                    + "判为 EPSG:%d，需确认",
                            minX, minY, bandOf(gaussCode), gaussCode));
        }
        return null;
    }

    /**
     * 按坐标值尝试匹配 CGCS2000 高斯 3 度带。
     *
     * <p>CGCS2000 3 度带 zone 25—66 对应 EPSG:4513—4554（实测确认）。
     * 带号 25—45 覆盖国境主要经度段（75°E—135°E）。</p>
     *
     * @param x 坐标 X（东坐标，可能带带号前缀）
     * @param y 坐标 Y（北坐标）
     * @return 匹配到的 EPSG，未匹配返回 null
     */
    private Integer tryGauss3Degree(double x, double y) {
        // 北坐标：中国境内纬度 3°—54° 对应约 33 万—600 万米
        if (y < 0 || y > 6_000_000) {
            return null;
        }
        // 东坐标：3 度带 CM 格式约 3.5e5—6.5e5（不带带号）；
        // 带带号格式为 带号×1e6 + 偏移，约 2.5e7—4.5e7
        long xi = (long) Math.abs(x);
        int band;
        if (xi >= 350_000 && xi <= 650_000) {
            // 不带带号（CJ 格式）：无法从坐标反推带号，按经度反推不可靠，放弃
            return null;
        } else if (xi >= 25_000_000L && xi <= 45_999_999L) {
            band = (int) (xi / 1_000_000L);
        } else {
            return null;
        }
        if (band < 25 || band > 45) {
            return null;
        }
        return epsgOfBand(band);
    }

    /**
     * 3 度带带号转 EPSG（CGCS2000）。
     *
     * @param band 带号 25—66
     * @return EPSG 码，越界返回 null
     */
    public static Integer epsgOfBand(int band) {
        if (band < 25 || band > 66) {
            return null;
        }
        // 实测：EPSG:4513 = zone 25，依次递增
        return 4513 + (band - 25);
    }

    /**
     * EPSG 转 3 度带带号。
     *
     * @param epsg EPSG 码
     * @return 带号，非 3 度带返回 -1
     */
    public static int bandOf(int epsg) {
        if (epsg >= 4513 && epsg <= 4554) {
            return 25 + (epsg - 4513);
        }
        return -1;
    }

    /**
     * 生成兜底候选列表。
     *
     * <p>依据 §4.5：四级全失败时返回候选列表（4490、4326、3857、高斯 3 度带 25—45 带），
     * 由用户确认。这里按 bbox 特征裁剪，避免给用户几十个无关选项。</p>
     *
     * @param layer 图层
     * @return 候选列表
     */
    public List<CrsCandidate> candidates(SpatialLayer layer) {
        Envelope bbox = layer == null ? null : layer.getBbox();
        if (bbox == null || bbox.isEmpty()) {
            return List.of(
                    new CrsCandidate(4490, "CGCS2000 地理坐标", "坐标到小数点后 6—8 位"),
                    new CrsCandidate(4326, "WGS84 地理坐标", "同 4490，差异厘米级"),
                    new CrsCandidate(3857, "Web 墨卡托", "X 1.2e7—1.4e7、Y 2.5e6—5.6e6"));
        }
        boolean geographic = bbox.getMinX() >= CN_MIN_LON && bbox.getMaxX() <= CN_MAX_LON
                && bbox.getMinY() >= CN_MIN_LAT && bbox.getMaxY() <= CN_MAX_LAT;
        if (geographic) {
            return List.of(
                    new CrsCandidate(4490, "CGCS2000 地理坐标", "经纬度落在国境内，政务交换主流口径"),
                    new CrsCandidate(4326, "WGS84 地理坐标", "经纬度落在国境内，GPS 采集常见"));
        }
        return List.of(
                new CrsCandidate(3857, "Web 墨卡托", "网络地图切片衍生数据"));
    }
}
