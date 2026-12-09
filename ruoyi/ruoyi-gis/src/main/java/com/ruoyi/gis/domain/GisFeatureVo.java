package com.ruoyi.gis.domain;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 要素视图对象（API-501 ~ API-507）。
 *
 * <p>依据：详细设计 §6.9。与统一模型 {@code SpatialFeature} 的区别：
 * 本类是<b>接口层</b>对象，几何用 GeoJSON 风格的 Map 承载（便于前端直接消费），
 * 属性用 Map；服务层再转换成 JTS + PostGIS。</p>
 *
 * @author 项目实施组
 */
public class GisFeatureVo {

    /** 操作类型：INSERT / UPSERT / UPDATE / DELETE */
    private String op;
    /** 要素唯一标识 */
    private String featureUuid;
    /** 几何（GeoJSON 结构：{type, coordinates}） */
    private Map<String, Object> geometry;
    /** 属性 */
    private Map<String, Object> properties = new LinkedHashMap<>();
    /** 版本号（乐观锁） */
    private Integer version;
    /** 内部主键（查询出参） */
    private Long fid;

    public String getOp() { return op; }
    public void setOp(String op) { this.op = op; }
    public String getFeatureUuid() { return featureUuid; }
    public void setFeatureUuid(String featureUuid) { this.featureUuid = featureUuid; }
    public Map<String, Object> getGeometry() { return geometry; }
    public void setGeometry(Map<String, Object> geometry) { this.geometry = geometry; }
    public Map<String, Object> getProperties() { return properties; }
    public void setProperties(Map<String, Object> properties) {
        this.properties = properties == null ? new LinkedHashMap<>() : properties;
    }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public Long getFid() { return fid; }
    public void setFid(Long fid) { this.fid = fid; }
}
