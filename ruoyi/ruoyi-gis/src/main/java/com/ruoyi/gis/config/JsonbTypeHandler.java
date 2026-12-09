package com.ruoyi.gis.config;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.postgresql.util.PGobject;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * PostgreSQL jsonb 类型处理器。
 *
 * <h3>为什么需要它</h3>
 * GIS 数据源 JDBC URL 配了 {@code stringtype=unspecified}（RuoYi 多数据源切换所需）。
 * 该参数会让 JDBC 驱动把 String 参数以 <b>unknown 类型</b> 发送，
 * 此时 SQL 里写 {@code cast(? as jsonb)} 或 {@code cast(? as text)}
 * 都可能报：
 * <pre>
 *   ERROR: could not determine data type of parameter $3
 * </pre>
 * 因为驱动根本没有告诉服务端这个参数是什么类型。
 *
 * <p>正解是用 {@link PGobject} 显式声明类型为 jsonb，让驱动发送
 * {@code ?::jsonb} 语义的参数。</p>
 *
 * <h3>用法</h3>
 * 在 Mapper XML 的字段上指定：
 * <pre>
 *   #{fieldDefs, typeHandler=com.ruoyi.gis.config.JsonbTypeHandler}
 * </pre>
 *
 * @author 项目实施组
 */
public class JsonbTypeHandler extends BaseTypeHandler<String> {

    private static final String JSONB = "jsonb";

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, String parameter, JdbcType jdbcType)
            throws SQLException {
        PGobject obj = new PGobject();
        obj.setType(JSONB);
        obj.setValue(parameter);
        ps.setObject(i, obj);
    }

    @Override
    public String getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return rs.getString(columnName);
    }

    @Override
    public String getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return rs.getString(columnIndex);
    }

    @Override
    public String getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return cs.getString(columnIndex);
    }
}
