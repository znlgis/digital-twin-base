package com.ruoyi.gis.spatial.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 写出请求。
 *
 * @author 项目实施组
 */
public class WriteRequest {

    /** 写出格式：SHP / GEOJSON / POSTGIS */
    public static final String TYPE_SHP = "SHP";
    /** 写出格式：GeoJSON */
    public static final String TYPE_GEOJSON = "GEOJSON";
    /** 写出格式：PostGIS */
    public static final String TYPE_POSTGIS = "POSTGIS";

    /** 目标类型 */
    private String targetType;

    /** 输出路径或连接串 */
    private String path;

    /** PostGIS 表名，须已通过 createTable 创建 */
    private String tableName;

    /** 目标坐标系，默认 4490 */
    private int srid = 4490;

    /** SHP 编码，默认 GBK */
    private String encoding = "GBK";

    /** 追加写（true）或覆盖写（false） */
    private boolean append;

    /** 批量提交条数，默认 1000 */
    private int batchSize = 1000;

    /** 目标字段定义，用于类型转换与名称截断 */
    private List<FieldDef> fieldDefs = new ArrayList<>();

    public String getTargetType() {
        return targetType;
    }

    public void setTargetType(String targetType) {
        this.targetType = targetType;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public String getTableName() {
        return tableName;
    }

    public void setTableName(String tableName) {
        this.tableName = tableName;
    }

    public int getSrid() {
        return srid;
    }

    public void setSrid(int srid) {
        this.srid = srid;
    }

    public String getEncoding() {
        return encoding;
    }

    public void setEncoding(String encoding) {
        this.encoding = encoding;
    }

    public boolean isAppend() {
        return append;
    }

    public void setAppend(boolean append) {
        this.append = append;
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public List<FieldDef> getFieldDefs() {
        return fieldDefs;
    }

    public void setFieldDefs(List<FieldDef> fieldDefs) {
        this.fieldDefs = fieldDefs == null ? new ArrayList<>() : fieldDefs;
    }
}
