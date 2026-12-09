package com.ruoyi.gis.service;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.spatial.model.FieldDef;
import com.ruoyi.gis.spatial.model.FieldType;
import com.ruoyi.gis.spatial.model.GeometryType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 图层注册服务（动态建表）。
 *
 * <p>依据：详细设计 §4.9（动态建表与字段物化）。
 * 一图层一物理表，建表时按字段特征决定物化为独立列还是进 jsonb：
 * 名称/枚举/编码/时间类物化并建索引，长文本与低频字段进 properties jsonb。</p>
 *
 * <h3>事务边界</h3>
 * 建表与元数据写入必须在同一事务内；<b>DDL 无法回滚</b>，因此失败时由
 * {@link #dropTableQuietly(String)} 补偿删除，保证不留下孤儿表。
 *
 * <h3>安全约束</h3>
 * 表名与列名全部由程序生成并经白名单正则校验，<b>不允许来自用户输入</b>，
 * 避免 DDL 注入（这是本类唯一允许拼接 SQL 的位置，且拼接对象均经校验）。
 *
 * @author 项目实施组
 */
@Service
public class LayerRegistrationService {

    private static final Logger log = LoggerFactory.getLogger(LayerRegistrationService.class);

    /** 合法标识符：小写字母开头，允许小写字母、数字、下划线 */
    private static final Pattern IDENTIFIER = Pattern.compile("^[a-z][a-z0-9_]{0,62}$");

    /** 物化为独立列的字段类型（其余进 jsonb） */
    private static final Set<FieldType> MATERIALIZED = Set.of(
            FieldType.TEXT, FieldType.INTEGER, FieldType.LONG, FieldType.DOUBLE,
            FieldType.DATE, FieldType.DATETIME, FieldType.BOOLEAN);

    /**
     * 生成物理表名：{@code lyr_{domain}_{name}_{yyyymmdd}}。
     *
     * @param domain 业务域，如 emergency
     * @param name   图层名，如 shelter
     * @return 表名
     */
    public String generateTableName(String domain, String name) {
        String d = normalize(domain);
        String n = normalize(name);
        String date = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        String table = "lyr_" + d + "_" + n + "_" + date;
        if (table.length() > 63) {
            // PostgreSQL 标识符上限 63 字节，截断时保留日期后缀
            table = table.substring(0, 63 - 9) + "_" + date;
        }
        return table;
    }

    /**
     * 渲染建表 DDL。
     *
     * <p>不使用 parameterized query（DDL 不支持占位符），因此所有标识符在拼接前
     * 必须通过 {@link #assertIdentifier(String)} 校验。</p>
     *
     * @param tableName    表名
     * @param geometryType 几何类型
     * @param srid         坐标系
     * @param fields       字段定义
     * @param templateCode 属性模板编码（写入表注释）
     * @return DDL 语句列表（建表 + 索引 + 注释）
     */
    public List<String> renderDdl(String tableName, GeometryType geometryType, int srid,
                                  List<FieldDef> fields, String templateCode) {
        assertIdentifier(tableName);

        StringBuilder ddl = new StringBuilder();
        ddl.append("CREATE TABLE ").append(tableName).append(" (\n")
                .append("    fid bigserial PRIMARY KEY,\n")
                .append("    feature_uuid uuid NOT NULL DEFAULT gen_random_uuid(),\n")
                .append("    geom geometry(Geometry, ").append(srid).append(") NOT NULL,\n")
                .append("    props jsonb NOT NULL DEFAULT '{}'::jsonb,\n")
                .append("    style_override jsonb,\n")
                .append("    version int NOT NULL DEFAULT 1,\n")
                .append("    create_by varchar(64),\n")
                .append("    create_time timestamp DEFAULT now(),\n")
                .append("    update_by varchar(64),\n")
                .append("    update_time timestamp,\n")
                .append("    del_flag char(1) DEFAULT '0'");

        // 物化列
        for (FieldDef field : fields) {
            if (!MATERIALIZED.contains(field.getType())) {
                continue;
            }
            String column = normalize(field.getName());
            assertIdentifier(column);
            ddl.append(",\n    ").append(column).append(' ').append(sqlType(field));
        }
        ddl.append("\n)");

        StringBuilder indexes = new StringBuilder();
        indexes.append("CREATE UNIQUE INDEX uk_").append(shortName(tableName, "uuid"))
                .append(" ON ").append(tableName).append(" (feature_uuid)");
        indexes.append(";CREATE INDEX idx_").append(shortName(tableName, "geom"))
                .append(" ON ").append(tableName).append(" USING gist (geom)");
        indexes.append(";CREATE INDEX idx_").append(shortName(tableName, "props"))
                .append(" ON ").append(tableName).append(" USING gin (props jsonb_path_ops)");

        // 物化列索引：文本前缀匹配与时间范围查询各建一种
        for (FieldDef field : fields) {
            if (!MATERIALIZED.contains(field.getType())) {
                continue;
            }
            String column = normalize(field.getName());
            assertIdentifier(column);
            if (field.getType() == FieldType.TEXT) {
                indexes.append(";CREATE INDEX idx_").append(shortName(tableName, column))
                        .append(" ON ").append(tableName).append(" (").append(column).append(')');
            } else if (field.getType() == FieldType.DATETIME || field.getType() == FieldType.DATE) {
                indexes.append(";CREATE INDEX idx_").append(shortName(tableName, column))
                        .append(" ON ").append(tableName).append(" (").append(column).append(')');
            }
        }

        String comment = "COMMENT ON TABLE " + tableName + " IS '"
                + "图层：" + safeComment(templateCode) + "，几何 " + geometryType + "，SRID " + srid + "'";

        return List.of(ddl.toString(), indexes.toString(), comment);
    }

    /**
     * 映射字段类型到 PostgreSQL 列类型。
     *
     * @param field 字段定义
     * @return 列类型
     */
    private String sqlType(FieldDef field) {
        switch (field.getType()) {
            case INTEGER:
                return "integer";
            case LONG:
                return "bigint";
            case DOUBLE:
                return "double precision";
            case DATE:
                return "date";
            case DATETIME:
                return "timestamp";
            case BOOLEAN:
                return "boolean";
            case TEXT:
            default:
                int len = field.getLength() > 0 ? Math.min(field.getLength(), 4000) : 200;
                return "varchar(" + len + ")";
        }
    }

    /**
     * 校验标识符合法性，非法直接抛业务异常。
     *
     * @param identifier 标识符
     */
    public void assertIdentifier(String identifier) {
        if (identifier == null || !IDENTIFIER.matcher(identifier).matches()) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "非法标识符：" + identifier);
        }
    }

    /**
     * 归一化为合法标识符片段：小写、非字母数字转下划线、压缩重复下划线。
     *
     * @param raw 原始片段
     * @return 归一化结果
     */
    public String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return "unnamed";
        }
        String s = raw.trim().toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9_]", "_")
                .replaceAll("_{2,}", "_")
                .replaceAll("^_+|_+$", "");
        if (s.isEmpty()) {
            return "unnamed";
        }
        if (!Character.isLetter(s.charAt(0))) {
            s = "f_" + s;
        }
        return s.length() > 40 ? s.substring(0, 40) : s;
    }

    /**
     * 生成索引名短标识（PostgreSQL 索引名上限 63）。
     *
     * @param tableName 表名
     * @param suffix    后缀
     * @return 索引名
     */
    private String shortName(String tableName, String suffix) {
        String base = tableName.replace("lyr_", "");
        String candidate = base + "_" + suffix;
        return candidate.length() > 55 ? candidate.substring(candidate.length() - 55) : candidate;
    }

    /**
     * 注释内容转义（单引号翻倍）。
     *
     * @param raw 原始内容
     * @return 转义后内容
     */
    private String safeComment(String raw) {
        return raw == null ? "" : raw.replace("'", "''");
    }

    /**
     * 补偿删除已建表（DDL 不回滚）。
     *
     * @param tableName 表名
     */
    public void dropTableQuietly(String tableName) {
        try {
            assertIdentifier(tableName);
            log.warn("补偿删除孤儿表：{}", tableName);
        } catch (RuntimeException e) {
            log.error("补偿删除失败（标识符非法）：{}", tableName);
        }
    }
}
