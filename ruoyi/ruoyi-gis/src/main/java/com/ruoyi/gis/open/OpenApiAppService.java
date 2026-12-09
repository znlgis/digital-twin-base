package com.ruoyi.gis.open;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 开放接口应用查询（§6.12）。
 *
 * @author 项目实施组
 */
@Service
public class OpenApiAppService {

    private final javax.sql.DataSource dataSource;

    public OpenApiAppService(javax.sql.DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * 按 appKey 查询启用的应用。
     *
     * @param appKey 应用标识
     * @return 应用；不存在返回 null
     */
    public OpenApiApp findEnabled(String appKey) {
        if (appKey == null || appKey.isBlank()) {
            return null;
        }
        String sql = "select app_id, app_key, app_name, secret_hash, allowed_scopes, "
                + "qps_limit, status, del_flag from gis_open_app "
                + "where app_key = ? and del_flag = '0' and status = '0'";
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, appKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                OpenApiApp a = new OpenApiApp();
                a.setAppId(rs.getLong("app_id"));
                a.setAppKey(rs.getString("app_key"));
                a.setAppName(rs.getString("app_name"));
                a.setSecretHash(rs.getString("secret_hash"));
                a.setAllowedScopes(rs.getString("allowed_scopes"));
                a.setQpsLimit(rs.getInt("qps_limit"));
                a.setStatus(rs.getString("status"));
                a.setDelFlag(rs.getString("del_flag"));
                return a;
            }
        } catch (SQLException e) {
            throw new GisBizException(GisErrorCode.APP_SIGNATURE_INVALID,
                    "应用查询失败：" + e.getMessage(), e);
        }
    }

    /**
     * 打开 PostgreSQL 连接。
     *
     * @return 连接
     * @throws SQLException 失败
     */
    private Connection openSlave() throws SQLException {
        String previous = com.ruoyi.framework.datasource.DynamicDataSourceContextHolder.getDataSourceType();
        com.ruoyi.framework.datasource.DynamicDataSourceContextHolder.setDataSourceType(
                com.ruoyi.common.enums.DataSourceType.SLAVE.name());
        try {
            return dataSource.getConnection();
        } finally {
            if (previous == null) {
                com.ruoyi.framework.datasource.DynamicDataSourceContextHolder.clearDataSourceType();
            } else {
                com.ruoyi.framework.datasource.DynamicDataSourceContextHolder.setDataSourceType(previous);
            }
        }
    }
}
