package com.ruoyi.gis.config;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

/**
 * PostgreSQL {@code uuid} 列 ↔ {@link UUID} 的 MyBatis 处理器。
 *
 * <p><b>为什么必须有它</b>：MyBatis 没有内置 UUID 处理器。XML 里写
 * {@code property="plotId"} 而实体字段是 {@code UUID} 时，映射解析阶段就会抛
 * {@code IllegalStateException: No typehandler found for property plotId}——
 * 注意是<b>解析期</b>失败，不是执行期。整座应用起不来，而被 Mock 掉的 Mapper 的单测
 * 永远发现不了（单测不解析 XML）。</p>
 *
 * <p>第一版没有它，四个标绘实体（EmgPlot / EmgPlotPerm / EmgPlotAction / EmgPlotLog）
 * 全部踩中；MyBatis 遇到第一个就中止，所以日志里只看到 EmgPlotActionMapper，
 * 修完一个还会冒出下一个。</p>
 *
 * <p><b>为什么放在 ruoyi-gis 而不是 ruoyi-emg</b>：UUID 是全库通用的 PG 类型处理，
 * 属数据访问基础设施，与业务语义无关。更要紧的是<b>装配开关</b>：类型处理器由
 * mybatis-config.xml 无条件实例化，若类在业务模块里，{@code --emg.enabled=false}
 * 启动时仍会加载 com.ruoyi.emg 类，P12-33「关闭业务后无业务类加载」当场失效。
 * 放在平台实现层（始终在类路径上）可以两全。</p>
 *
 * <p><b>为什么不用 javaType 逐个标注</b>：四个实体、多份 XML 都得标，漏一处就在启动时炸；
 * 而且 UUID 是这批表的通用主键类型，集中注册一次更可靠。</p>
 *
 * <p><b>为什么读回时兼容 String</b>：不同驱动/连接参数下 {@code getObject} 可能返回
 * UUID 也可能返回字符串，直接强转会 ClassCastException。这里两种都接住。</p>
 *
 * @author 项目实施组
 */
public class UuidTypeHandler extends BaseTypeHandler<UUID> {

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, UUID parameter, JdbcType jdbcType)
            throws SQLException {
        // PostgreSQL JDBC 认识 java.util.UUID，setObject 会直接绑成 uuid 类型；
        // 若驱动不认，回退到字符串形式（服务端 CAST 仍能接受）。
        try {
            ps.setObject(i, parameter);
        } catch (SQLException e) {
            ps.setString(i, parameter.toString());
        }
    }

    @Override
    public UUID getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return toUuid(rs.getObject(columnName));
    }

    @Override
    public UUID getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return toUuid(rs.getObject(columnIndex));
    }

    @Override
    public UUID getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return toUuid(cs.getObject(columnIndex));
    }

    /**
     * 把驱动返回值统一转成 UUID。
     *
     * @param value 驱动返回值（UUID 或字符串或 null）
     * @return UUID；空值返回 null
     */
    private UUID toUuid(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof UUID uuid) {
            return uuid;
        }
        return UUID.fromString(String.valueOf(value));
    }
}