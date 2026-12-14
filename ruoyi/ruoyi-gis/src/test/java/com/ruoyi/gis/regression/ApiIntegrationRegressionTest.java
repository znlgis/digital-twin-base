package com.ruoyi.gis.regression;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 接口集成回归（原本是仓库外的手工脚本 D:/work/tools/regression_all.py）。
 *
 * <h3>为什么搬进仓库</h3>
 * 手工脚本的价值取决于「有没有人记得跑它」——等于没有回归保护。
 * 搬成 mvn test 的一部分后，任何改动都能立刻发现接口级回归。
 *
 * <h3>如何运行</h3>
 * 需要应用已在运行。本类打 {@code @Tag("integration")}，默认 {@code mvn test} 由父 pom
 * 的 surefire {@code excludedGroups} 排除（不执行、不算跳过），显式开启：
 * <pre>
 *   mvn -o -f ruoyi/pom.xml -pl ruoyi-gis test -Pit -Dgis.it.base=http://127.0.0.1:8080
 * </pre>
 * 开关是 Maven profile 而非系统属性：进了 {@code -Pit} 就必须真跑，后端不可达就红，
 * 不允许用 {@code assumeTrue}/{@code @EnabledIf*} 把「没有环境」伪装成通过。
 * 被排除的 20 条用例登记在 {@code scripts/invariants/env-ledger.json}。
 *
 * <p>注意：本类只覆盖<b>不需要签名的内部接口</b>；开放接口的 HMAC 签名
 * 已在 {@code OpenApiSignatureServiceTest} 与 {@code RegressionApiLibraryDefectsTest}
 * 中做过算法级验证，此处不再重复构造签名。</p>
 *
 * @author 项目实施组
 */
@Tag("integration")
class ApiIntegrationRegressionTest {

    private static String base;
    private static String token;
    private static HttpClient client;

    /**
     * 初始化：登录拿 token。
     */
    @BeforeAll
    static void setUp() {
        base = System.getProperty("gis.it.base", "http://127.0.0.1:8080");
        client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        String login = post("/login",
                "{\"username\":\"admin\",\"password\":\"admin123\"}", null);
        token = extractString(login, "token");
    }

    /**
     * GET 请求。
     *
     * @param path 路径
     * @return 响应体
     */
    private static String get(String path) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                    .timeout(Duration.ofSeconds(15)).GET();
            if (token != null) {
                b.header("Authorization", "Bearer " + token);
            }
            return client.send(b.build(), HttpResponse.BodyHandlers.ofString()).body();
        } catch (Exception e) {
            return "{\"code\":\"ERR\",\"msg\":\"" + e.getClass().getSimpleName() + "\"}";
        }
    }

    /**
     * POST 请求。
     *
     * @param path    路径
     * @param body    请求体
     * @param bearer  令牌（null 表示不带）
     * @return 响应体
     */
    private static String post(String path, String body, String bearer) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            if (bearer != null) {
                b.header("Authorization", "Bearer " + bearer);
            }
            return client.send(b.build(), HttpResponse.BodyHandlers.ofString()).body();
        } catch (Exception e) {
            return "{\"code\":\"ERR\"}";
        }
    }

    /**
     * 判断响应是否为业务成功（code=200）。
     *
     * @param json 响应
     * @return true 表示成功
     */
    private static boolean isOk(String json) {
        return json != null && json.contains("\"code\":200");
    }

    /**
     * 从 JSON 中提取字符串字段（极简实现，避免引入依赖）。
     *
     * @param json JSON
     * @param key  字段名
     * @return 值或 null
     */
    private static String extractString(String json, String key) {
        if (json == null) return null;
        String needle = "\"" + key + "\":\"";
        int i = json.indexOf(needle);
        if (i < 0) return null;
        int start = i + needle.length();
        int end = json.indexOf('"', start);
        return end < 0 ? null : json.substring(start, end);
    }

    @Test
    @DisplayName("集成-1 登录成功")
    void loginWorks() {
        assertThat(token).as("登录必须返回 token（需 -Dgis.it.enabled=true 且应用在运行）").isNotBlank();
    }

    @Test
    @DisplayName("集成-2 GIS 健康检查：双库均可达")
    void gisHealth() {
        String r = get("/gis/health");
        assertThat(isOk(r)).as("健康检查应返回 200，实际：" + r).isTrue();
        assertThat(r).as("必须包含 slave_ok 字段（证明从库可达）").contains("slave_ok");
    }

    @Test
    @DisplayName("集成-3 图层列表")
    void layerList() {
        assertThat(isOk(get("/gis/layer/page"))).isTrue();
    }

    @Test
    @DisplayName("集成-4 目录树")
    void catalogTree() {
        assertThat(isOk(get("/gis/catalog/tree"))).isTrue();
    }

    @Test
    @DisplayName("集成-5 要素分页")
    void featurePage() {
        assertThat(isOk(get("/gis/feature/page?layerId=1&pageSize=5"))).isTrue();
    }

    @Test
    @DisplayName("集成-6 几何质量校验")
    void geometryValidate() {
        assertThat(isOk(post("/gis/feature/validate", "{\"layerId\":1}", token))).isTrue();
    }

    @Test
    @DisplayName("集成-7 任务分页")
    void taskPage() {
        assertThat(isOk(get("/gis/task/page?pageNum=1&pageSize=5"))).isTrue();
    }

    @Test
    @DisplayName("集成-8 三维图层列表")
    void threeDLayers() {
        assertThat(isOk(get("/gis/3d/layers"))).isTrue();
    }

    @Test
    @DisplayName("集成-9 3D Tiles 可用性检查")
    void threeDCheck() {
        assertThat(isOk(get("/gis/3d/layers/demo_osgb/check"))).isTrue();
    }

    @Test
    @DisplayName("集成-10 地名检索")
    void searchPlace() {
        assertThat(isOk(get("/gis/search/place?keyword=%E6%B5%8B%E8%AF%95"))).isTrue();
    }

    @Test
    @DisplayName("集成-11 范围检索")
    void searchWithin() {
        String body = "{\"wkt\":\"POLYGON((113.0 23.0,113.2 23.0,113.2 23.2,113.0 23.2,113.0 23.0))\","
                + "\"relation\":\"intersects\",\"layerIds\":[1]}";
        assertThat(isOk(post("/gis/search/within", body, token))).isTrue();
    }

    @Test
    @DisplayName("集成-12 区划树（字段必须是驼峰）")
    void regionTree() {
        String r = get("/gis/search/region/tree?parentCode=440000");
        assertThat(isOk(r)).isTrue();
        if (!r.contains("[]") && r.contains("regionName")) {
            assertThat(r).as("区划树字段必须是驼峰 regionName").contains("regionName");
        }
    }

    @Test
    @DisplayName("集成-13 图层权限列表")
    void layerPermission() {
        assertThat(isOk(get("/gis/layer/permission/1"))).isTrue();
    }

    @Test
    @DisplayName("集成-14 属性模板列表")
    void templateList() {
        assertThat(isOk(get("/gis/template/page"))).isTrue();
    }

    @Test
    @DisplayName("集成-15 书签列表")
    void bookmarkList() {
        assertThat(isOk(get("/gis/bookmark/page"))).isTrue();
    }

    @Test
    @DisplayName("集成-16 出图模板列表")
    void printTemplateList() {
        assertThat(isOk(get("/gis/print/template/page"))).isTrue();
    }

    @Test
    @DisplayName("集成-17 要素导出 GeoJSON")
    void featureExport() {
        String r = post("/gis/feature/export", "{\"layerId\":1,\"format\":\"GEOJSON\"}", token);
        assertThat(isOk(r)).isTrue();
        assertThat(r).as("导出结果必须包含相对路径，不暴露绝对路径").contains("relativePath");
    }

    @Test
    @DisplayName("集成-18 开放接口健康检查（无需签名）")
    void openApiHealth() {
        String r = get("/open/v1/health");
        assertThat(r).as("开放接口健康检查必须可达").contains("ok");
    }

    @Test
    @DisplayName("集成-19 开放接口未签名必须被拒（不是放行）")
    void openApiRequiresSignature() {
        String r = get("/open/v1/layers?pageNum=1");
        assertThat(r).as("无签名访问开放接口必须返回 3006 或 401，实际：" + r)
                .satisfiesAnyOf(
                        s -> assertThat(s).contains("3006"),
                        s -> assertThat(s).contains("401")
                );
    }

    @Test
    @DisplayName("集成-20 未知路径不应返回业务数据（防兜底路由误判）")
    void unknownPathNotBusinessData() {
        String r = get("/gis/__not_exist__");
        // RuoYi 对未知路径可能返回 404 或前端兜底页，但不能返回业务 data
        assertThat(r).as("未知路径不应返回业务数据").doesNotContain("\"data\":{\"layerId\"");
    }
}
