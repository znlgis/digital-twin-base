package com.ruoyi.gis.task.handler;

import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.task.TaskContext;
import com.ruoyi.gis.task.TaskHandler;
import com.ruoyi.gis.task.TaskType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;

/**
 * MVT 服务发布处理器（WBS-P110 / API-110）。
 *
 * <p>依据：详细设计 §6.8、§11.1 路由与发布记录模型。</p>
 *
 * <h3>为什么不需要"生成瓦片"</h3>
 * pg_tileserv 是 <b>PostGIS 表直切</b>的矢量瓦片服务：只要要素表有
 * {@code geometry} 列与 SRID，它就能按 {@code /public.{table}/{z}/{x}/{y}.pbf} 实时切片，
 * <b>无需预生成、无需注册</b>（本环境实测：直接请求已有 lyr_ 表返回 200）。
 *
 * <p>因此"发布"MVT 的实质是：</p>
 * <ol>
 *   <li>校验表可被 pg_tileserv 服务（存在 geometry 列且有 SRID）；</li>
 *   <li>做一次健康探测确认瓦片可获取；</li>
 *   <li>写入 {@code gis_layer_publish} 记录（含 service_url），供前端与开放接口使用；</li>
 *   <li>把旧版本发布记录下线（{@code offline_time}），保持"同版本同类型唯一"。</li>
 * </ol>
 *
 * @author 项目实施组
 */
@Component
public class MvtPublishHandler implements TaskHandler {

    private static final Logger log = LoggerFactory.getLogger(MvtPublishHandler.class);

    /** 发布版本号：P1 阶段固定 v1，后续按增量递增 */
    private static final String VERSION = "v1";

    private final DataSource dataSource;

    /** pg_tileserv 服务地址（容器内或本机） */
    @Value("${gis.publish.tileserv-url:http://127.0.0.1:7800}")
    private String tileservUrl;

    /** 对外可访问的瓦片基址（经 Nginx 反代后） */
    @Value("${gis.publish.tile-base-url:/tilejson}")
    private String tileBaseUrl;

    public MvtPublishHandler(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public TaskType supportType() {
        return TaskType.MVT_PUBLISH;
    }

    @Override
    public void handle(TaskContext context) throws Exception {
        String layerCode = readParam(context, "layerCode");
        context.progress(10, "校验图层可发布性");

        // 1) 查询图层与物理表
        String tableName;
        long layerId;
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(
                     "select layer_id, table_name from gis_layer "
                             + "where layer_code = ? and del_flag = '0'")) {
            ps.setString(1, layerCode);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw context.fail(GisErrorCode.LAYER_NOT_FOUND, "图层不存在或已停用：" + layerCode);
                }
                layerId = rs.getLong("layer_id");
                tableName = rs.getString("table_name");
            }
        }
        if (tableName == null || tableName.isBlank()) {
            throw context.fail(GisErrorCode.LAYER_NOT_FOUND,
                    "图层尚未关联物理表，请先完成数据导入：" + layerCode);
        }
        context.checkpoint("读取元信息完成");

        // 2) 校验表可被 pg_tileserv 服务
        context.progress(30, "校验要素表");
        assertServiceable(context, tableName);

        // 3) 探测 pg_tileserv 可用性
        context.progress(50, "探测瓦片服务");
        String serviceUrl = tileBaseUrl + "/public." + tableName + "/{z}/{x}/{y}.pbf";
        probeTileserv(context, tableName);

        // 4) 写发布记录（同图层同类型旧版本下线）
        context.progress(80, "写入发布记录");
        long publishId = writePublishRecord(context, layerId, serviceUrl);

        context.progress(100, "完成");
        log.info("MVT 发布完成：图层 {}（id={}），表 {}，发布记录 {}，serviceUrl={}",
                layerCode, layerId, tableName, publishId, serviceUrl);
    }

    /**
     * 校验表存在几何列且有 SRID。
     *
     * @param context   任务上下文
     * @param tableName 表名
     */
    private void assertServiceable(TaskContext context, String tableName) {
        String sql = "select count(*) from geometry_columns where f_table_name = ? and srid > 0";
        try (Connection conn = openSlave();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, tableName);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                if (rs.getInt(1) == 0) {
                    throw context.fail(GisErrorCode.PUBLISH_FAILED,
                            "表 " + tableName + " 无有效 geometry 列或 SRID，pg_tileserv 无法切片");
                }
            }
        } catch (SQLException e) {
            throw context.fail(GisErrorCode.PUBLISH_FAILED, "校验要素表失败：" + e.getMessage());
        }
    }

    /**
     * 探测 pg_tileserv 能否返回瓦片（请求 z=0/x=0/y=0）。
     *
     * @param context   任务上下文
     * @param tableName 表名
     */
    private void probeTileserv(TaskContext context, String tableName) {
        String url = tileservUrl + "/public." + tableName + "/0/0/0.pbf";
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5)).build();
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10)).GET().build();
            HttpResponse<Void> resp = client.send(req, HttpResponse.BodyHandlers.discarding());
            if (resp.statusCode() != 200) {
                throw context.fail(GisErrorCode.PUBLISH_FAILED,
                        "pg_tileserv 探测失败（HTTP " + resp.statusCode() + "）：" + url);
            }
        } catch (java.io.IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            throw context.fail(GisErrorCode.DEPENDENCY_UNAVAILABLE,
                    "无法连接 pg_tileserv（" + tileservUrl + "）：" + e.getMessage());
        }
    }

    /**
     * 写入发布记录：旧记录下线 + 新记录插入（同事务）。
     *
     * @param context    任务上下文
     * @param layerId    图层 ID
     * @param serviceUrl 服务地址
     * @return 新发布记录 ID
     */
    private long writePublishRecord(TaskContext context, long layerId, String serviceUrl) {
        try (Connection conn = openSlave()) {
            conn.setAutoCommit(false);
            try {
                // 同图层同类型旧版本下线（保留历史，§6.3.3 offline_time 语义）
                try (PreparedStatement off = conn.prepareStatement(
                        "update gis_layer_publish set offline_time = now(), publish_status = '2' "
                                + "where layer_id = ? and service_type = 'MVT' and offline_time is null")) {
                    off.setLong(1, layerId);
                    off.executeUpdate();
                }
                try (PreparedStatement ins = conn.prepareStatement(
                        "insert into gis_layer_publish "
                                + "(layer_id, service_type, service_url, srid, version, publish_status, publish_time) "
                                + "values (?, 'MVT', ?, 3857, ?, '1', now()) returning publish_id")) {
                    ins.setLong(1, layerId);
                    ins.setString(2, serviceUrl);
                    ins.setString(3, VERSION);
                    try (ResultSet rs = ins.executeQuery()) {
                        rs.next();
                        long id = rs.getLong(1);
                        conn.commit();
                        return id;
                    }
                }
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            // 2016 服务发布失败
            throw context.fail(GisErrorCode.PUBLISH_FAILED, "写入发布记录失败：" + e.getMessage());
        }
    }

    /**
     * 打开 PostgreSQL 连接（发布记录与要素表都在 GIS 库）。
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

    /**
     * 读取任务参数。
     *
     * @param context 上下文
     * @param key     键
     * @return 值
     */
    private String readParam(TaskContext context, String key) {
        com.alibaba.fastjson2.JSONObject root =
                com.alibaba.fastjson2.JSON.parseObject(context.getParamsJson());
        Object v = root.get(key);
        if (v == null) {
            throw context.fail(GisErrorCode.PARAM_MISSING, "任务参数缺少字段：" + key);
        }
        return String.valueOf(v);
    }
}
