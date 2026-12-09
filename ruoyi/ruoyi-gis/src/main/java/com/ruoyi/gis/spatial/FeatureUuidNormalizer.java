package com.ruoyi.gis.spatial;

import com.ruoyi.gis.spatial.model.SpatialFeature;
import com.ruoyi.gis.spatial.model.SpatialLayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

/**
 * 要素标识归一化工具。
 *
 * <p>依据：详细设计 §1.4.2（要素标识）——{@code feature_uuid} 由服务端生成 UUID v4，
 * 全局唯一，导出时写入属性字段。</p>
 *
 * <h3>为什么需要归一化</h3>
 * 各数据来源的原始要素 ID 都不是 UUID：
 * <ul>
 *   <li>SHP：{@code sample_poi.1}（图层名.序号）</li>
 *   <li>CAD：{@code feature-0}（GDAL 转 GeoJSON 时的自增编号）</li>
 * </ul>
 * 直接写入 PostgreSQL 的 {@code uuid} 列会报
 * {@code invalid input syntax for type uuid}。原始 ID 保留到属性 {@code source_id}，
 * 便于溯源与重复导入比对。
 *
 * <p>本工具由 SHP 与 CAD 两条导入链路共用，避免各写一份（曾因 CAD 漏写导致导入失败）。</p>
 *
 * @author 项目实施组
 */
public final class FeatureUuidNormalizer {

    private static final Logger log = LoggerFactory.getLogger(FeatureUuidNormalizer.class);

    /** 原始 ID 保留到该属性键 */
    public static final String SOURCE_ID = "source_id";

    private FeatureUuidNormalizer() {
    }

    /**
     * 归一化图层内所有要素标识为 UUID v4。
     *
     * <p>已是合法 UUID 的保持不变（保证重复导入同一数据时主键稳定）；
     * 原始值写入 {@code props.source_id}。</p>
     *
     * @param layer 图层（就地修改）
     * @return 新生成的 UUID 数量
     */
    public static int normalize(SpatialLayer layer) {
        if (layer == null || layer.getFeatures() == null) {
            return 0;
        }
        int generated = 0;
        for (SpatialFeature feature : layer.getFeatures()) {
            String original = feature.getFeatureUuid();
            if (isUuid(original)) {
                continue;
            }
            if (original != null && !original.isBlank()) {
                feature.put(SOURCE_ID, original);
            }
            feature.setFeatureUuid(UUID.randomUUID().toString());
            generated++;
        }
        if (generated > 0) {
            log.debug("要素标识归一：生成 {} 个 UUID", generated);
        }
        return generated;
    }

    /**
     * 判断字符串是否为合法 UUID。
     *
     * @param value 待判定值
     * @return true 表示合法 UUID
     */
    public static boolean isUuid(String value) {
        if (value == null || value.length() != 36) {
            return false;
        }
        try {
            UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
