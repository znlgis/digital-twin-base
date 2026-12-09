package com.ruoyi.gis.spatial.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 结构化属性过滤条件。
 *
 * <p>由"字段 / 操作符 / 值"三元组组成，适配层据此拼装<b>参数化</b> SQL。
 * 明确禁止传入自由 SQL 片段：这是防注入的第一道边界。</p>
 *
 * @author 项目实施组
 */
public class AttributeFilter {

    /** 逻辑连接符 */
    public enum Logic {
        /** 与 */
        AND,
        /** 或 */
        OR
    }

    /** 比较操作符 */
    public enum Operator {
        /** 等于 */
        EQ,
        /** 不等于 */
        NE,
        /** 大于 */
        GT,
        /** 大于等于 */
        GE,
        /** 小于 */
        LT,
        /** 小于等于 */
        LE,
        /** 模糊匹配，值需自带通配符语义 */
        LIKE,
        /** 包含于，值需为集合 */
        IN,
        /** 为空 */
        IS_NULL,
        /** 不为空 */
        IS_NOT_NULL,
        /** 区间，值需为二元组 */
        BETWEEN
    }

    /** 单条条件 */
    public static class Condition {
        private String field;
        private Operator operator;
        private Object value;
        private Object value2;

        public Condition() {
        }

        public Condition(String field, Operator operator, Object value) {
            this.field = field;
            this.operator = operator;
            this.value = value;
        }

        public Condition(String field, Operator operator, Object value, Object value2) {
            this.field = field;
            this.operator = operator;
            this.value = value;
            this.value2 = value2;
        }

        public String getField() {
            return field;
        }

        public void setField(String field) {
            this.field = field;
        }

        public Operator getOperator() {
            return operator;
        }

        public void setOperator(Operator operator) {
            this.operator = operator;
        }

        public Object getValue() {
            return value;
        }

        public void setValue(Object value) {
            this.value = value;
        }

        public Object getValue2() {
            return value2;
        }

        public void setValue2(Object value2) {
            this.value2 = value2;
        }
    }

    /** 条件列表 */
    private List<Condition> conditions = new ArrayList<>();

    /** 条件之间的连接方式，默认 AND */
    private Logic logic = Logic.AND;

    public AttributeFilter add(String field, Operator operator, Object value) {
        if (conditions == null) {
            conditions = new ArrayList<>();
        }
        conditions.add(new Condition(field, operator, value));
        return this;
    }

    public List<Condition> getConditions() {
        return conditions;
    }

    public void setConditions(List<Condition> conditions) {
        this.conditions = conditions == null ? new ArrayList<>() : conditions;
    }

    public Logic getLogic() {
        return logic;
    }

    public void setLogic(Logic logic) {
        this.logic = logic;
    }

    /**
     * 是否为空条件（不做属性过滤）。
     *
     * @return true 表示空条件
     */
    public boolean isEmpty() {
        return conditions == null || conditions.isEmpty();
    }
}
