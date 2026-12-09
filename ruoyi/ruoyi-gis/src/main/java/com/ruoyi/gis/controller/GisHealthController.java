package com.ruoyi.gis.controller;

import com.ruoyi.common.annotation.Anonymous;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.gis.service.GisTaskService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * GIS 自检接口（双数据源连通性）。
 *
 * <p>用于 P1 阶段验证 A 方案双库配置是否生效：
 * master 应为 MySQL（RuoYi 系统表），slave 应为 PostgreSQL（GIS 业务表）。
 * 该接口为运维/自检用途，{@code @Anonymous} 便于容器健康检查。</p>
 *
 * @author 项目实施组
 */
@RestController
@RequestMapping("/gis/health")
public class GisHealthController {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private GisTaskService taskService;

    /**
     * 双库连通性自检。
     *
     * @return 两库版本与关键表计数
     */
    @Anonymous
    @GetMapping
    public AjaxResult health() {
        Map<String, Object> result = new LinkedHashMap<>();
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            result.put("driver", conn.getMetaData().getDriverName());
            result.put("url", conn.getMetaData().getURL());
            try (ResultSet rs = st.executeQuery("SELECT 1")) {
                rs.next();
                result.put("alive", rs.getInt(1) == 1);
            }
        } catch (Exception e) {
            result.put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        // 走 @DataSource(SLAVE) 的真实业务查询，验证切面生效
        try {
            result.put("gis_task_pending", taskService.countByStatus("PENDING"));
            result.put("slave_ok", true);
        } catch (Exception e) {
            result.put("slave_ok", false);
            result.put("slave_error", e.getClass().getSimpleName() + ": "
                    + (e.getMessage() == null ? "" : e.getMessage().substring(0, Math.min(200, e.getMessage().length()))));
        }
        return AjaxResult.success(result);
    }
}
