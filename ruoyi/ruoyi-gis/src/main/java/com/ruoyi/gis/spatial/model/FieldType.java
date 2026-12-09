package com.ruoyi.gis.spatial.model;

/**
 * 属性字段类型。
 *
 * <p>用于跨格式的类型映射：Shapefile 的 DBF 类型、GeoJSON 的 JSON 类型、
 * PostgreSQL 的列类型在此收敛。读写实现按本枚举做类型转换与长度截断。</p>
 *
 * @author 项目实施组
 */
public enum FieldType {

    /** 文本 */
    TEXT,
    /** 整型 */
    INTEGER,
    /** 长整型 */
    LONG,
    /** 双精度浮点 */
    DOUBLE,
    /** 日期（yyyy-MM-dd） */
    DATE,
    /** 时间戳（yyyy-MM-dd HH:mm:ss） */
    DATETIME,
    /** 布尔 */
    BOOLEAN,
    /** 几何列，仅内部使用，不写入属性字段列表 */
    GEOMETRY;

    /**
     * 是否属于可直接物化为数据库列的标量类型。
     *
     * @return true 表示标量类型
     */
    public boolean isScalar() {
        return this != GEOMETRY;
    }
}
