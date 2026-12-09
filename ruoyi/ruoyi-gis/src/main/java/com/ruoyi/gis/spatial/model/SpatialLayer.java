package com.ruoyi.gis.spatial.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 统一图层模型。
 *
 * <p>适配层的核心数据结构：所有格式差异（SHP 字段名截断、GeoJSON 嵌套属性、
 * FileGDB 多图层、PostGIS 几何类型差异）在读入时被抹平为
 * "字段列表 + 几何列表 + 坐标系"，上层拿到的永远是结构一致的数据。</p>
 *
 * @author 项目实施组
 */
public class SpatialLayer {

    /** 图层名 */
    private String layerName;

    /** 坐标系 EPSG 代码，默认 4490（CGCS2000 地理坐标） */
    private int srid = 4490;

    /** 几何类型 */
    private GeometryType geometryType = GeometryType.GEOMETRY;

    /** 经纬度范围 */
    private Envelope bbox;

    /** 字段定义 */
    private List<FieldDef> fields = new ArrayList<>();

    /** 要素列表 */
    private List<SpatialFeature> features = new ArrayList<>();

    /** 源数据字符集，读入时检测结果，写出时目标编码 */
    private String encoding;

    /**
     * 要素数量。
     *
     * @return 要素条数
     */
    public int size() {
        return features == null ? 0 : features.size();
    }

    /**
     * 追加要素并累积外接矩形。
     *
     * @param feature 要素
     * @return 当前对象
     */
    public SpatialLayer addFeature(SpatialFeature feature) {
        if (features == null) {
            features = new ArrayList<>();
        }
        features.add(feature);
        if (feature.getGeometry() != null && !feature.getGeometry().isEmpty()) {
            org.locationtech.jts.geom.Envelope env = feature.getGeometry().getEnvelopeInternal();
            Envelope merged = new Envelope(env.getMinX(), env.getMinY(), env.getMaxX(), env.getMaxY());
            this.bbox = bbox == null ? merged : bbox.union(merged);
        }
        return this;
    }

    /**
     * 按字段名追加字段定义，已存在同名字段则忽略。
     *
     * @param field 字段定义
     * @return 当前对象
     */
    public SpatialLayer addField(FieldDef field) {
        if (fields == null) {
            fields = new ArrayList<>();
        }
        if (fields.stream().noneMatch(f -> f.getName().equals(field.getName()))) {
            fields.add(field);
        }
        return this;
    }

    public String getLayerName() {
        return layerName;
    }

    public void setLayerName(String layerName) {
        this.layerName = layerName;
    }

    public int getSrid() {
        return srid;
    }

    public void setSrid(int srid) {
        this.srid = srid;
    }

    public GeometryType getGeometryType() {
        return geometryType;
    }

    public void setGeometryType(GeometryType geometryType) {
        this.geometryType = geometryType;
    }

    public Envelope getBbox() {
        return bbox;
    }

    public void setBbox(Envelope bbox) {
        this.bbox = bbox;
    }

    public List<FieldDef> getFields() {
        return fields;
    }

    public void setFields(List<FieldDef> fields) {
        this.fields = fields == null ? new ArrayList<>() : fields;
    }

    public List<SpatialFeature> getFeatures() {
        return features;
    }

    public void setFeatures(List<SpatialFeature> features) {
        this.features = features == null ? new ArrayList<>() : features;
    }

    public String getEncoding() {
        return encoding;
    }

    public void setEncoding(String encoding) {
        this.encoding = encoding;
    }

    @Override
    public String toString() {
        return "SpatialLayer{" + layerName + ", srid=" + srid + ", type=" + geometryType
                + ", features=" + size() + '}';
    }
}
