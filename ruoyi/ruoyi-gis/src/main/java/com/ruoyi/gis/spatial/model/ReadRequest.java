package com.ruoyi.gis.spatial.model;

/**
 * 读取请求。
 *
 * <p>统一承载文件与数据库两种来源：{@code path} 为文件路径（相对 /data 根）时按格式读取，
 * 为 JDBC 连接标识时读 {@code subTable} 指定的表。</p>
 *
 * @author 项目实施组
 */
public class ReadRequest {

    /** 文件路径（相对 /data 根）或 PostGIS 连接标识 */
    private String path;

    /** 图层名，多图层容器（FileGDB、GeoPackage）时必填 */
    private String layerName;

    /** PostGIS 表名，path 为连接标识时使用 */
    private String subTable;

    /** 空间过滤，WKT；null 表示不裁剪 */
    private String spatialFilterWkt;

    /**
     * 结构化属性过滤。
     * 由适配层拼装参数化 SQL，禁止传入自由 SQL 片段。
     */
    private AttributeFilter attributeFilter;

    /** 字符集；null 表示自动检测 */
    private String encoding;

    /** 读取上限；null 表示不限（内存保护另有限制） */
    private Integer maxFeatures;

    /** 是否读取几何；false 时只读属性 */
    private boolean withGeometry = true;

    /**
     * 构造文件读取请求。
     *
     * @param path 文件路径（相对 /data 根）
     * @return 读取请求
     */
    public static ReadRequest ofFile(String path) {
        ReadRequest request = new ReadRequest();
        request.path = path;
        return request;
    }

    /**
     * 构造数据库表读取请求。
     *
     * @param jdbcId 连接标识
     * @param table  表名
     * @return 读取请求
     */
    public static ReadRequest ofTable(String jdbcId, String table) {
        ReadRequest request = new ReadRequest();
        request.path = jdbcId;
        request.subTable = table;
        return request;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public String getLayerName() {
        return layerName;
    }

    public void setLayerName(String layerName) {
        this.layerName = layerName;
    }

    public String getSubTable() {
        return subTable;
    }

    public void setSubTable(String subTable) {
        this.subTable = subTable;
    }

    public String getSpatialFilterWkt() {
        return spatialFilterWkt;
    }

    public void setSpatialFilterWkt(String spatialFilterWkt) {
        this.spatialFilterWkt = spatialFilterWkt;
    }

    public AttributeFilter getAttributeFilter() {
        return attributeFilter;
    }

    public void setAttributeFilter(AttributeFilter attributeFilter) {
        this.attributeFilter = attributeFilter;
    }

    public String getEncoding() {
        return encoding;
    }

    public void setEncoding(String encoding) {
        this.encoding = encoding;
    }

    public Integer getMaxFeatures() {
        return maxFeatures;
    }

    public void setMaxFeatures(Integer maxFeatures) {
        this.maxFeatures = maxFeatures;
    }

    public boolean isWithGeometry() {
        return withGeometry;
    }

    public void setWithGeometry(boolean withGeometry) {
        this.withGeometry = withGeometry;
    }
}
