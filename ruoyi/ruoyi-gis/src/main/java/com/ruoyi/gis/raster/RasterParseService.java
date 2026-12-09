package com.ruoyi.gis.raster;

import com.ruoyi.gis.cad.GdalCliRunner;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 影像解析服务（API-305）。
 *
 * <p>依据：详细设计 §8.5（正射影像控制点校正流程）。影像上图的判定树只有一层：
 * <b>有地理参考直接切片，无地理参考走控制点校正</b>。判定依据是 GDAL 读出的投影信息，
 * 不依据文件扩展名或用户描述。</p>
 *
 * <h3>实现方式</h3>
 * 用 {@code gdalinfo -json} 读取元信息（GDAL 3.x 支持 JSON 输出，比解析文本稳定）。
 * 关注字段：
 * <ul>
 *   <li>{@code size} —— 宽高像素；</li>
 *   <li>{@code bands} —— 波段数与数据类型；</li>
 *   <li>{@code coordinateSystem.wkt} —— 是否存在地理参考；</li>
 *   <li>{@code cornerCoordinates} —— 影像范围。</li>
 * </ul>
 *
 * @author 项目实施组
 */
@Service
public class RasterParseService {

    private static final Logger log = LoggerFactory.getLogger(RasterParseService.class);

    /** 支持的影像扩展名 */
    private static final List<String> SUPPORTED = List.of(
            ".tif", ".tiff", ".img", ".jp2", ".png", ".jpg", ".jpeg", ".vrt");

    private final GdalCliRunner gdal;

    public RasterParseService(GdalCliRunner gdal) {
        this.gdal = gdal;
    }

    /**
     * 影像解析结果（对应 API-305 出参）。
     */
    public static class RasterInspectResult {
        /** 宽度（像素） */
        private int width;
        /** 高度（像素） */
        private int height;
        /** 波段数 */
        private int bandCount;
        /** 波段数据类型（如 Byte / UInt16） */
        private List<String> bandTypes = new ArrayList<>();
        /** 是否含地理参考 */
        private boolean hasGeoReference;
        /** 坐标系 WKT（无参考时为 null） */
        private String crsWkt;
        /** 范围 [minX, minY, maxX, maxY] */
        private double[] extent;
        /** 是否需要控制点校正（无地理参考时为 true） */
        private boolean needsGcp;
        /** 驱动名（GTiff / PNG …） */
        private String driver;
        /** 提示信息 */
        private String message;

        // getters / setters
        public int getWidth() { return width; }
        public void setWidth(int width) { this.width = width; }
        public int getHeight() { return height; }
        public void setHeight(int height) { this.height = height; }
        public int getBandCount() { return bandCount; }
        public void setBandCount(int bandCount) { this.bandCount = bandCount; }
        public List<String> getBandTypes() { return bandTypes; }
        public void setBandTypes(List<String> bandTypes) { this.bandTypes = bandTypes; }
        public boolean isHasGeoReference() { return hasGeoReference; }
        public void setHasGeoReference(boolean hasGeoReference) { this.hasGeoReference = hasGeoReference; }
        public String getCrsWkt() { return crsWkt; }
        public void setCrsWkt(String crsWkt) { this.crsWkt = crsWkt; }
        public double[] getExtent() { return extent; }
        public void setExtent(double[] extent) { this.extent = extent; }
        public boolean isNeedsGcp() { return needsGcp; }
        public void setNeedsGcp(boolean needsGcp) { this.needsGcp = needsGcp; }
        public String getDriver() { return driver; }
        public void setDriver(String driver) { this.driver = driver; }
        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
    }

    /**
     * 解析影像元信息（同步，目标 < 5 秒）。
     *
     * @param path 影像路径
     * @return 解析结果
     */
    public RasterInspectResult inspect(Path path) {
        if (path == null || !Files.exists(path)) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "影像文件不存在：" + path);
        }
        String name = path.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        if (SUPPORTED.stream().noneMatch(name::endsWith)) {
            throw new GisBizException(GisErrorCode.UNSUPPORTED_FORMAT,
                    "不支持的影像格式：" + path.getFileName() + "，支持 " + String.join("/", SUPPORTED));
        }

        String json = gdal.gdalinfoJson(path);
        com.alibaba.fastjson2.JSONObject root;
        try {
            root = com.alibaba.fastjson2.JSON.parseObject(json);
        } catch (RuntimeException e) {
            throw new GisBizException(GisErrorCode.SPATIAL_PARSE_FAILED,
                    "解析 gdalinfo 输出失败：" + e.getMessage());
        }

        RasterInspectResult r = new RasterInspectResult();
        r.setDriver(root.getString("driverShortName"));

        com.alibaba.fastjson2.JSONArray size = root.getJSONArray("size");
        if (size != null && size.size() >= 2) {
            r.setWidth(size.getIntValue(0));
            r.setHeight(size.getIntValue(1));
        }

        // 波段
        com.alibaba.fastjson2.JSONArray bands = root.getJSONArray("bands");
        if (bands != null) {
            r.setBandCount(bands.size());
            List<String> types = new ArrayList<>();
            for (int i = 0; i < bands.size(); i++) {
                types.add(bands.getJSONObject(i).getString("type"));
            }
            r.setBandTypes(types);
        }

        // 地理参考：coordinateSystem.wkt 存在且非空
        com.alibaba.fastjson2.JSONObject cs = root.getJSONObject("coordinateSystem");
        String wkt = cs == null ? null : cs.getString("wkt");
        boolean hasGeoRef = wkt != null && !wkt.isBlank();
        r.setHasGeoReference(hasGeoRef);
        r.setCrsWkt(hasGeoRef ? wkt : null);
        r.setNeedsGcp(!hasGeoRef);

        // 范围：优先 cornerCoordinates.upperLeft/lowerRight
        com.alibaba.fastjson2.JSONObject corner = root.getJSONObject("cornerCoordinates");
        if (corner != null) {
            double[] ul = toXY(corner, "upperLeft");
            double[] lr = toXY(corner, "lowerRight");
            if (ul != null && lr != null) {
                r.setExtent(new double[]{ul[0], lr[1], lr[0], ul[1]});
            }
        }

        r.setMessage(hasGeoRef
                ? "影像含地理参考，可直接切片发布"
                : "影像无地理参考，需控制点校正后才能发布（needsGcp=true）");
        log.info("影像解析：{} {}x{} {} 波段，地理参考={}，needsGcp={}",
                path.getFileName(), r.getWidth(), r.getHeight(), r.getBandCount(),
                r.isHasGeoReference(), r.isNeedsGcp());
        return r;
    }

    /**
     * 读取 cornerCoordinates 中某个角点的 [x, y]。
     *
     * @param corner 角点对象
     * @param key    键名
     * @return 坐标数组或 null
     */
    private double[] toXY(com.alibaba.fastjson2.JSONObject corner, String key) {
        com.alibaba.fastjson2.JSONArray arr = corner.getJSONArray(key);
        if (arr == null || arr.size() < 2) {
            return null;
        }
        return new double[]{arr.getDoubleValue(0), arr.getDoubleValue(1)};
    }
}
