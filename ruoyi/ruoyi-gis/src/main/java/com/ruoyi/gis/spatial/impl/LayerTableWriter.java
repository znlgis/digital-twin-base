package com.ruoyi.gis.spatial.impl;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.spatial.model.SpatialFeature;
import org.locationtech.jts.geom.Geometry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

/**
 * 要素物理表写入器。
 *
 * <p>依据：详细设计 §4.9（动态建表与字段物化）、§8.3（SHP 上图流程）。
 * 承担 DDL 执行与批量要素写入，是整个空间管道中唯一直接拼装 SQL 的地方。</p>
 *
 * <h3>安全边界</h3>
 * <ul>
 *   <li>DDL 由 {@link com.ruoyi.gis.service.LayerRegistrationService#renderDdl} 生成，
 *       其中所有标识符已做白名单校验；</li>
 *   <li>DML 使用 {@link PreparedStatement} 占位符，属性值不拼接进 SQL；</li>
 *   <li>几何以 WKT + ST_GeomFromText 传入，同样走占位符。</li>
 * </ul>
 *
 * @author 项目实施组
 */
@Component
public class LayerTableWriter {

    private static final Logger log = LoggerFactory.getLogger(LayerTableWriter.class);

    private final DataSource dataSource;

    public LayerTableWriter(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * 取得指向 PostgreSQL 的连接。
     *
     * <p>本类由 worker 线程调用，必须保证上下文为 SLAVE；若调用方未压栈
     * （如从 app 侧同步调用），这里补一次，避免 DDL 打到 MySQL 上。</p>
     *
     * @return 连接（调用方负责关闭）
     * @throws SQLException 取连接失败
     */
    private Connection openSlaveConnection() throws SQLException {
        String previous = com.ruoyi.framework.datasource.DynamicDataSourceContextHolder.getDataSourceType();
        com.ruoyi.framework.datasource.DynamicDataSourceContextHolder.setDataSourceType(
                com.ruoyi.common.enums.DataSourceType.SLAVE.name());
        try {
            // getConnection() 时 DynamicDataSource 依据上下文决定目标库；
            // 连接一旦返回即已绑定 PG，随后恢复上下文不影响该连接
            return dataSource.getConnection();
        } finally {
            if (previous == null) {
                com.ruoyi.framework.datasource.DynamicDataSourceContextHolder.clearDataSourceType();
            } else {
                com.ruoyi.framework.datasource.DynamicDataSourceContextHolder.setDataSourceType(previous);
            }
        }
    }

    /**
     * 执行建表 DDL（建表 + 索引 + 注释）。
     *
     * @param ddl 语句列表
     */
    public void createTable(List<String> ddl) {
        try (Connection conn = openSlaveConnection();
             Statement st = conn.createStatement()) {
            conn.setAutoCommit(true);
            for (String sql : ddl) {
                // 一条语句可能含多个由分号分隔的索引定义
                for (String part : sql.split(";")) {
                    String trimmed = part.trim();
                    if (!trimmed.isEmpty()) {
                        st.execute(trimmed);
                    }
                }
            }
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.TASK_EXECUTE_FAILED,
                    "建表失败：" + e.getMessage(), e);
        }
    }

    /**
     * 批量写入要素。
     *
     * <p>所有属性统一写入 props jsonb（物化列在 P1 后续阶段按模板映射补全）；
     * 几何以 WKT 传入并由 PostGIS 转换。</p>
     *
     * @param tableName 表名（已校验）
     * @param features  要素列表
     * @param srid      坐标系
     */
    public void insertBatch(String tableName, List<SpatialFeature> features, int srid) {
        if (features == null || features.isEmpty()) {
            return;
        }
        String sql = "INSERT INTO " + tableName
                + " (feature_uuid, geom, props, create_time)"
                + " VALUES (CAST(? AS uuid), ST_GeomFromText(?, " + srid + "), CAST(? AS jsonb), now())";
        try (Connection conn = openSlaveConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                for (SpatialFeature f : features) {
                    Geometry geom = f.getGeometry();
                    if (geom == null || geom.isEmpty()) {
                        continue;
                    }
                    ps.setString(1, f.getFeatureUuid());
                    ps.setString(2, geom.toText());
                    ps.setString(3, toJson(f.getProperties()));
                    ps.addBatch();
                }
                ps.executeBatch();
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.TASK_EXECUTE_FAILED,
                    "要素写入失败：" + e.getMessage(), e);
        }
    }

    /**
     * 更新图层元数据（要素数、表名、几何类型、坐标系）。
     *
     * @param layerCode     图层编码
     * @param tableName     物理表名
     * @param featureCount  要素数
     * @param geometryType  几何类型
     * @param srid          坐标系
     */
    public void updateLayerStats(String layerCode, String tableName, int featureCount,
                                 String geometryType, int srid) {
        String sql = "UPDATE gis_layer SET table_name = ?, feature_count = ?, geometry_type = ?,"
                + " srid = ?, update_time = now() WHERE layer_code = ?";
        try (Connection conn = openSlaveConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, tableName);
            ps.setInt(2, featureCount);
            ps.setString(3, geometryType);
            ps.setInt(4, srid);
            ps.setString(5, layerCode);
            ps.executeUpdate();
        } catch (SQLException e) {
            log.warn("图层元数据更新失败（图层可能尚未注册）：{}", e.getMessage());
        }
    }

    /**
     * 属性 Map 转 JSON 字符串。
     *
     * <p>P1 阶段用简易序列化；属性仅包含字符串/数值/布尔，不涉及嵌套对象。</p>
     *
     * @param props 属性
     * @return JSON
     */
    private String toJson(Map<String, Object> props) {
        if (props == null || props.isEmpty()) {
            return "{}";
        }
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> entry : props.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('"').append(escape(entry.getKey())).append("\":");
            Object v = entry.getValue();
            if (v == null) {
                sb.append("null");
            } else if (v instanceof Number || v instanceof Boolean) {
                sb.append(v);
            } else {
                sb.append('"').append(escape(String.valueOf(v))).append('"');
            }
        }
        return sb.append('}').toString();
    }

    /**
     * JSON 字符串转义。
     *
     * @param s 原始串
     * @return 转义后串
     */
    private String escape(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }
}
