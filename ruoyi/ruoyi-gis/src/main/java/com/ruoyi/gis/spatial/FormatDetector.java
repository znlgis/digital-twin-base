package com.ruoyi.gis.spatial;

import com.ruoyi.gis.spatial.model.FormatType;

import java.util.Locale;

/**
 * 格式探测器。
 *
 * <p>按扩展名与路径特征判定数据格式。判定失败返回 {@link FormatType#UNKNOWN}，
 * 由调用方决定抛 1002（不支持的文件格式）还是走人工指定入口。</p>
 *
 * @author 项目实施组
 */
public final class FormatDetector {

    private FormatDetector() {
    }

    /**
     * 探测数据格式。
     *
     * @param path 文件路径或连接标识，可为空
     * @return 数据格式，无法判定返回 UNKNOWN
     */
    public static FormatType detect(String path) {
        if (path == null || path.isBlank()) {
            return FormatType.UNKNOWN;
        }
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.startsWith("jdbc:postgresql:") || lower.startsWith("postgis:")) {
            return FormatType.POSTGIS;
        }
        int dot = lower.lastIndexOf('.');
        if (dot < 0 || dot == lower.length() - 1) {
            return FormatType.UNKNOWN;
        }
        String ext = lower.substring(dot + 1);
        switch (ext) {
            case "zip":
            case "shp":
                return FormatType.SHP;
            case "geojson":
            case "json":
                return FormatType.GEOJSON;
            case "gpkg":
                return FormatType.GEOPACKAGE;
            case "gdb":
                return FormatType.FILEGDB;
            default:
                return FormatType.UNKNOWN;
        }
    }
}
