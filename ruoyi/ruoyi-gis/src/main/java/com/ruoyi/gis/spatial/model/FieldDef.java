package com.ruoyi.gis.spatial.model;

import java.util.Objects;

/**
 * 字段定义。
 *
 * <p>承载名称、类型与约束三要素，用于读入时的类型归一、写出时的列创建与
 * Shapefile 的字段名截断（10 字符）判断。</p>
 *
 * @author 项目实施组
 */
public class FieldDef {

    /** 字段名（库内小写下划线；SHP 写出时按 DBF 规则截断） */
    private String name;

    /** 显示别名，可为空 */
    private String alias;

    /** 字段类型 */
    private FieldType type;

    /** 长度，文本字段有效；0 表示不限 */
    private int length;

    /** 小数位，数值字段有效 */
    private int scale;

    /** 是否允许为空 */
    private boolean nullable = true;

    public FieldDef() {
    }

    public FieldDef(String name, FieldType type) {
        this.name = name;
        this.type = type;
    }

    public FieldDef(String name, FieldType type, int length, int scale, boolean nullable) {
        this.name = name;
        this.type = type;
        this.length = length;
        this.scale = scale;
        this.nullable = nullable;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getAlias() {
        return alias;
    }

    public void setAlias(String alias) {
        this.alias = alias;
    }

    public FieldType getType() {
        return type;
    }

    public void setType(FieldType type) {
        this.type = type;
    }

    public int getLength() {
        return length;
    }

    public void setLength(int length) {
        this.length = length;
    }

    public int getScale() {
        return scale;
    }

    public void setScale(int scale) {
        this.scale = scale;
    }

    public boolean isNullable() {
        return nullable;
    }

    public void setNullable(boolean nullable) {
        this.nullable = nullable;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof FieldDef)) {
            return false;
        }
        FieldDef that = (FieldDef) o;
        return Objects.equals(name, that.name) && type == that.type;
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, type);
    }

    @Override
    public String toString() {
        return "FieldDef{" + name + ", " + type + '}';
    }
}
