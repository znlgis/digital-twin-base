package com.ruoyi.gis.spatial.model;

import org.locationtech.jts.geom.Geometry;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 统一要素模型。
 *
 * <p>几何使用 JTS 类型（不是 OGU4J 封装类型）：JTS 是 GeoTools 的基础库，
 * 即使整体替换 OGU4J 实现，模型层与几何运算仍可复用。</p>
 *
 * @author 项目实施组
 */
public class SpatialFeature {

    /** 要素全局唯一标识，服务端生成 UUID v4，导出时写入属性字段 feature_uuid */
    private String featureUuid;

    /** 几何，JTS 类型 */
    private transient Geometry geometry;

    /** 属性，保持字段定义顺序 */
    private Map<String, Object> properties = new LinkedHashMap<>();

    public SpatialFeature() {
    }

    public SpatialFeature(String featureUuid, Geometry geometry, Map<String, Object> properties) {
        this.featureUuid = featureUuid;
        this.geometry = geometry;
        this.properties = properties == null ? new LinkedHashMap<>() : properties;
    }

    /**
     * 写入单个属性。
     *
     * @param name  字段名
     * @param value 值
     * @return 当前对象，便于链式调用
     */
    public SpatialFeature put(String name, Object value) {
        this.properties.put(name, value);
        return this;
    }

    public String getFeatureUuid() {
        return featureUuid;
    }

    public void setFeatureUuid(String featureUuid) {
        this.featureUuid = featureUuid;
    }

    public Geometry getGeometry() {
        return geometry;
    }

    public void setGeometry(Geometry geometry) {
        this.geometry = geometry;
    }

    public Map<String, Object> getProperties() {
        return properties;
    }

    public void setProperties(Map<String, Object> properties) {
        this.properties = properties == null ? new LinkedHashMap<>() : properties;
    }

    @Override
    public String toString() {
        return "SpatialFeature{" + featureUuid + ", props=" + properties.size() + '}';
    }
}
