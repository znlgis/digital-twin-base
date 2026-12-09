package com.ruoyi.gis.spatial.impl;

import com.ruoyi.gis.spatial.model.FieldDef;
import com.ruoyi.gis.spatial.model.FieldType;
import com.ruoyi.gis.spatial.model.GeometryType;
import com.ruoyi.gis.spatial.model.SpatialFeature;
import com.ruoyi.gis.spatial.model.SpatialLayer;
import com.znlgis.ogu4j.engine.enums.FieldDataType;
import com.znlgis.ogu4j.engine.model.layer.OguFeature;
import com.znlgis.ogu4j.engine.model.layer.OguField;
import com.znlgis.ogu4j.engine.model.layer.OguFieldValue;
import com.znlgis.ogu4j.engine.model.layer.OguLayer;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.ParseException;
import org.locationtech.jts.io.WKTReader;
import org.locationtech.jts.io.WKTWriter;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * OGU4J 模型与统一图层模型的转换器。
 *
 * <p>职责边界：本类只在 {@code com.ruoyi.gis.spatial} 包内使用，把 OGU4J 的
 * {@link OguLayer} 转换为与实现无关的 {@link SpatialLayer}。上层业务只见到后者，
 * 替换 OGU4J 实现时本类可整体丢弃。</p>
 *
 * <p>几何转换：OGU4J 要素以 WKT 字符串承载几何，转换为 JTS Geometry
 * （设计说明书 4.2 节【模型边界】：模型层用 JTS，不用 OGU4J 封装类型）。</p>
 *
 * @author 项目实施组
 */
@Component
public class OguLayerConverter {

    /** WKT 解析，非线程安全，每次新建 */
    private WKTReader newWktReader() {
        return new WKTReader();
    }

    /** WKT 写出 */
    private final WKTWriter wktWriter = new WKTWriter();

    /**
     * OGU4J 图层转换为统一模型。
     *
     * @param oguLayer OGU4J 图层
     * @return 统一图层模型
     */
    public SpatialLayer toSpatialLayer(OguLayer oguLayer) {
        SpatialLayer layer = new SpatialLayer();
        if (oguLayer == null) {
            return layer;
        }
        layer.setLayerName(oguLayer.getName());
        layer.setEncoding("UTF-8");
        if (oguLayer.getWkid() != null) {
            layer.setSrid(oguLayer.getWkid());
        }

        List<FieldDef> fields = new ArrayList<>();
        if (oguLayer.getFields() != null) {
            for (OguField oguField : oguLayer.getFields()) {
                fields.add(toFieldDef(oguField));
            }
        }
        layer.setFields(fields);

        List<SpatialFeature> features = new ArrayList<>();
        if (oguLayer.getFeatures() != null) {
            WKTReader reader = newWktReader();
            for (OguFeature oguFeature : oguLayer.getFeatures()) {
                SpatialFeature feature = new SpatialFeature();
                feature.setFeatureUuid(oguFeature.getId());
                // WKT 文本本身不含 SRID，必须由图层坐标系显式回填，
                // 否则写 PostGIS 时 SRID=0 会导致入错库或空间查询失效
                feature.setGeometry(withSrid(parseWkt(reader, oguFeature.getGeometry()), layer.getSrid()));
                feature.setProperties(toProperties(oguFeature.getAttributes()));
                features.add(feature);
            }
        }
        features.forEach(layer::addFeature);

        // 几何类型：先用 OGU4J 声明值，缺失时按首个非空几何推断
        layer.setGeometryType(toGeometryType(oguLayer.getGeometryType()));
        if (layer.getGeometryType() == GeometryType.GEOMETRY) {
            layer.setGeometryType(inferGeometryType(features));
        }
        return layer;
    }

    /**
     * OGU4J 字段转换为统一字段定义。
     *
     * @param oguField OGU4J 字段
     * @return 统一字段定义
     */
    public FieldDef toFieldDef(OguField oguField) {
        FieldDef def = new FieldDef();
        def.setName(oguField.getName());
        def.setAlias(oguField.getAlias());
        def.setType(toFieldType(oguField.getDataType()));
        def.setLength(oguField.getLength() == null ? 0 : oguField.getLength());
        def.setNullable(oguField.getNullable() == null || oguField.getNullable());
        return def;
    }

    /**
     * 字段数据类型映射：OGU4J 的 8 种类型收敛为底座统一类型。
     *
     * @param dataType OGU4J 字段类型
     * @return 统一字段类型
     */
    public FieldType toFieldType(FieldDataType dataType) {
        if (dataType == null) {
            return FieldType.TEXT;
        }
        switch (dataType) {
            case INTEGER:
                return FieldType.INTEGER;
            case LONG:
                return FieldType.LONG;
            case DOUBLE:
                return FieldType.DOUBLE;
            case DATE:
                return FieldType.DATE;
            case DATETIME:
                return FieldType.DATETIME;
            case BINARY:
                return FieldType.TEXT;
            case STRING:
            case TIME:
            default:
                return FieldType.TEXT;
        }
    }

    /**
     * 统一字段类型转 OGU4J 字段类型。
     *
     * @param type 统一字段类型
     * @return OGU4J 字段类型
     */
    public FieldDataType toFieldDataType(FieldType type) {
        if (type == null) {
            return FieldDataType.STRING;
        }
        switch (type) {
            case INTEGER:
                return FieldDataType.INTEGER;
            case LONG:
                return FieldDataType.LONG;
            case DOUBLE:
                return FieldDataType.DOUBLE;
            case DATE:
                return FieldDataType.DATE;
            case DATETIME:
                return FieldDataType.DATETIME;
            case BOOLEAN:
                // OGU4J 无布尔类型，落库用整型 0/1 承载
                return FieldDataType.INTEGER;
            case TEXT:
            default:
                return FieldDataType.STRING;
        }
    }

    /**
     * 几何类型映射。LINEARRING 与 GEOMETRYCOLLECTION 收敛为线/GEOMETRY。
     *
     * @param type OGU4J 几何类型
     * @return 统一几何类型
     */
    public GeometryType toGeometryType(com.znlgis.ogu4j.engine.enums.GeometryType type) {
        if (type == null) {
            return GeometryType.GEOMETRY;
        }
        switch (type) {
            case POINT:
                return GeometryType.POINT;
            case MULTIPOINT:
                return GeometryType.MULTIPOINT;
            case LINESTRING:
            case LINEARRING:
                return GeometryType.LINESTRING;
            case MULTILINESTRING:
                return GeometryType.MULTILINESTRING;
            case POLYGON:
                return GeometryType.POLYGON;
            case MULTIPOLYGON:
                return GeometryType.MULTIPOLYGON;
            case GEOMETRYCOLLECTION:
            default:
                return GeometryType.GEOMETRY;
        }
    }

    /**
     * WKT 转 JTS 几何；解析失败返回 null，由校验环节拦截上报 2004。
     *
     * @param reader WKT 解析器
     * @param wkt    WKT 文本
     * @return JTS 几何或 null
     */
    private Geometry parseWkt(WKTReader reader, String wkt) {
        if (wkt == null || wkt.isBlank()) {
            return null;
        }
        try {
            return reader.read(wkt);
        } catch (ParseException e) {
            return null;
        }
    }

    /**
     * 为几何回填坐标系。
     *
     * <p>JTS 的 WKTReader 不解析 SRID（WKB/WKT 标准不含 SRID 字段），
     * 适配层必须按图层坐标系显式设置，避免下游写入出现 SRID=0。</p>
     *
     * @param geometry 几何，可为 null
     * @param srid     坐标系代码
     * @return 回填 SRID 后的同一几何对象
     */
    private Geometry withSrid(Geometry geometry, int srid) {
        if (geometry != null) {
            geometry.setSRID(srid);
        }
        return geometry;
    }

    /**
     * 属性列表转 Map，保持字段顺序。
     *
     * @param attributes OGU4J 属性列表
     * @return 属性 Map
     */
    private Map<String, Object> toProperties(List<OguFieldValue> attributes) {
        Map<String, Object> props = new LinkedHashMap<>();
        if (attributes == null) {
            return props;
        }
        for (OguFieldValue value : attributes) {
            String fieldName = value.getFieldName();
            if (fieldName == null && value.getField() != null) {
                fieldName = value.getField().getName();
            }
            if (fieldName != null) {
                props.put(fieldName, value.getValue());
            }
        }
        return props;
    }

    /**
     * 按首个非空几何推断图层几何类型。
     *
     * @param features 要素列表
     * @return 推断出的几何类型，无法推断返回 GEOMETRY
     */
    private GeometryType inferGeometryType(List<SpatialFeature> features) {
        for (SpatialFeature feature : features) {
            Geometry geom = feature.getGeometry();
            if (geom != null && !geom.isEmpty()) {
                try {
                    return GeometryType.valueOf(geom.getGeometryType().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    return GeometryType.GEOMETRY;
                }
            }
        }
        return GeometryType.GEOMETRY;
    }

    /**
     * 统一模型转 OGU4J 图层（写出路径使用）。
     *
     * @param layer 统一图层模型
     * @return OGU4J 图层
     */
    public OguLayer toOguLayer(SpatialLayer layer) {
        OguLayer oguLayer = new OguLayer();
        oguLayer.setName(layer.getLayerName());
        oguLayer.setWkid(layer.getSrid());

        List<OguField> oguFields = new ArrayList<>();
        Map<String, OguField> fieldIndex = new LinkedHashMap<>();
        if (layer.getFields() != null) {
            for (FieldDef def : layer.getFields()) {
                OguField field = new OguField(def.getName(), def.getAlias(), toFieldDataType(def.getType()));
                field.setLength(def.getLength());
                field.setNullable(def.isNullable());
                oguFields.add(field);
                fieldIndex.put(def.getName(), field);
            }
        }
        oguLayer.setFields(oguFields);

        List<OguFeature> oguFeatures = new ArrayList<>();
        if (layer.getFeatures() != null) {
            for (SpatialFeature feature : layer.getFeatures()) {
                List<OguFieldValue> attrs = new ArrayList<>();
                if (feature.getProperties() != null) {
                    for (Map.Entry<String, Object> entry : feature.getProperties().entrySet()) {
                        OguField field = fieldIndex.get(entry.getKey());
                        if (field != null) {
                            attrs.add(new OguFieldValue(field, entry.getValue()));
                        }
                    }
                }
                String wkt = feature.getGeometry() == null ? null : wktWriter.write(feature.getGeometry());
                oguFeatures.add(new OguFeature(feature.getFeatureUuid(), wkt, attrs, null, null));
            }
        }
        oguLayer.setFeatures(oguFeatures);
        return oguLayer;
    }
}
