package com.ruoyi.gis.regression;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 构建与部署类历史缺陷回归（#10 #11 #15 #16 #17）。
 *
 * <p>这几类缺陷无法用运行时行为直接捕获（有的是编译期约束，
 * 有的是外部配置文件），因此通过<b>源码/配置文件内容断言</b>锁定。
 * 这类测试的价值在于：一旦有人"顺手清理"掉关键写法，测试立刻变红。</p>
 *
 * @author 项目实施组
 */
class RegressionBuildDeployDefectsTest {

    /**
     * 定位仓库根目录（从测试运行目录向上找 .git）。
     *
     * @return 仓库根
     */
    private Path repoRoot() {
        Path p = Path.of("").toAbsolutePath();
        for (int i = 0; i < 6 && p != null; i++) {
            if (Files.exists(p.resolve(".git"))) {
                return p;
            }
            p = p.getParent();
        }
        throw new IllegalStateException("找不到仓库根目录");
    }

    /**
     * 读文件内容。
     *
     * @param rel 相对仓库根的路径
     * @return 内容
     * @throws Exception 读失败
     */
    private String read(String rel) throws Exception {
        Path p = repoRoot().resolve(rel);
        assertThat(p).as("文件必须存在：" + rel).exists();
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    /* -------------------------------- #10 JSONB 参数类型推断失败 */

    @Test
    @DisplayName("#10 jsonb 参数必须用 PGobject 显式声明类型（stringtype=unspecified 下 cast(? as jsonb) 会失败）")
    void defect10_jsonbUsesPgObjectTypeHandler() throws Exception {
        // 回退修复会让它变红：若移除 JsonbTypeHandler 而改回 cast(? as jsonb)，
        // PostgreSQL 报 "could not determine data type of parameter $3"。
        String handler = read("ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/config/JsonbTypeHandler.java");
        assertThat(handler)
                .as("必须用 PGobject 显式声明 jsonb 类型")
                .contains("PGobject");
        assertThat(handler)
                .as("必须设置类型为 jsonb")
                .contains("jsonb");

        // 模板 Mapper 必须真正引用了这个 handler
        String mapper = read("ruoyi/ruoyi-gis/src/main/resources/mapper/gis/GisTemplateMapper.xml");
        assertThat(mapper)
                .as("模板 Mapper 的 jsonb 字段必须引用 JsonbTypeHandler")
                .contains("JsonbTypeHandler");
    }

    @Test
    @DisplayName("#10 要素服务的 jsonb 参数必须用 Types.OTHER 绑定")
    void defect10_featureServiceUsesTypesOther() throws Exception {
        String src = read("ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/service/GisFeatureService.java");
        assertThat(src)
                .as("jsonb 参数必须用 Types.OTHER 绑定，否则类型推断失败")
                .contains("Types.OTHER");
    }

    /* -------------------------------- #11 @DataSource 注解歧义 */

    @Test
    @DisplayName("#11 不得 import javax.sql.DataSource（与 RuoYi @DataSource 注解同名会歧义）")
    void defect11_noJavaxDataSourceImport() throws Exception {
        // 回退修复会让它变红：若有人加了 import javax.sql.DataSource，
        // 编译直接失败（"对 DataSource 的引用不明确"）。
        //
        // 这条测试的意义：编译失败本来就能发现，但只有编译时才发现，
        // 有人在 IDE 里自动补 import 后可能顺手改了注解，测试能提前定位原因。
        String src = read("ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/three/ThreeDLayerService.java");
        assertThat(src)
                .as("不得 import javax.sql.DataSource（与注解同名）")
                .doesNotContain("import javax.sql.DataSource;");
        assertThat(src)
                .as("数据源字段必须用全限定名声明")
                .contains("javax.sql.DataSource");
    }

    /* ------------------------- #15 Spring Security 抢在拦截器之前 */

    @Test
    @DisplayName("#15 开放接口必须加入 Security 白名单，否则拦截器永远不执行")
    void defect15_openApiInSecurityWhitelist() throws Exception {
        // 回退修复会让它变红：若移除白名单，所有 /open/v1/** 请求返回 401，
        // 自定义签名拦截器根本不会被调用。
        String cfg = read("ruoyi/ruoyi-framework/src/main/java/com/ruoyi/framework/config/SecurityConfig.java");
        assertThat(cfg)
                .as("开放接口必须在 Security 白名单中放行到 OpenApiInterceptor")
                .contains("/open/v1/**");
        assertThat(cfg)
                .as("必须注释说明 permitAll 不等于不鉴权，避免被误删")
                .contains("OpenApiInterceptor");
    }

    /* ------------------- #16 nginx proxy_pass 未剥离 /api 前缀 */

    @Test
    @DisplayName("#16 nginx 的 /api/ 反代必须带尾斜杠（否则前缀不被剥离，应用 401）")
    void defect16_nginxProxyPassStripsPrefix() throws Exception {
        // 回退修复会让它变红：若 proxy_pass 改回 http://gis_app;（无尾斜杠），
        // 请求 /api/gis/health 会被原样转发，应用匹配不到 → 401。
        String routes = read("deploy/nginx/conf.d/routes.conf");
        assertThat(routes)
                .as("proxy_pass 必须带尾斜杠以剥离 /api 前缀")
                .contains("proxy_pass http://gis_app/;");

        // 逐 location 断言，而不是全局"不得出现无尾斜杠"。
        //
        // 早先这里用的是全局否定断言：只要生效行里出现 proxy_pass http://gis_app;
        // 就判失败。它默认了"所有反向代理都该剥掉前缀"，而这个假设是错的——
        // 新增的 /ws/ 段必须<b>保留</b>路径（后端注册的就是 /ws/emg/room/{roomNo}），
        // 写成带尾斜杠反而会把 /ws/ 也剥掉，握手全部 404。
        //
        // 全局否定断言的坏处正在这里：它拦住了正确写法。改成按 location 分别断言，
        // 既能守住"该剥的必须剥"，也能守住"该留的必须留"。
        //
        // 注释里会描述"错误写法长什么样"（这是有价值的文档），所以断言只看生效行。
        assertThat(blockOf(routes, "location /api/"))
                .as("/api/ 必须剥前缀：应用侧路径是 /gis/health，不含 /api")
                .contains("proxy_pass http://gis_app/;");
        assertThat(blockOf(routes, "location /prod-api/"))
                .as("/prod-api/ 必须剥前缀：管理端 baseURL 是 /prod-api，应用侧仍是 /gis/...")
                .contains("proxy_pass http://gis_app/;");
        assertThat(blockOf(routes, "location /api/open/"))
                .as("/api/open/ 必须剥前缀：应用侧路径是 /open/v1/**")
                .contains("proxy_pass http://gis_app/;");

        // 反向守一条：WebSocket 段不能剥前缀。
        String wsBlock = blockOf(routes, "location /ws/");
        assertThat(wsBlock)
                .as("WebSocket 段必须存在，否则 /ws/emg/... 落进 SPA 兜底、握手拿到 index.html")
                .isNotEmpty();
        assertThat(wsBlock)
                .as("/ws/ 必须<b>保留</b>路径（无尾斜杠）：后端注册的端点是 /ws/emg/room/{roomNo}")
                .contains("proxy_pass http://gis_app;");
        assertThat(wsBlock)
                .as("/ws/ 必须转发 Upgrade/Connection，否则无法从 HTTP 升级到 WebSocket")
                .contains("Upgrade")
                .contains("Connection");
    }

    /**
     * 取出某个 location 块的文本（从 location 行到配对的花括号结束）。
     *
     * <p>按块断言而不是全局断言，是因为不同反向代理对前缀的处理要求相反：
     * /api/ 要剥、/ws/ 要留。全局规则必然会误伤其中一方。</p>
     *
     * @param conf       nginx 配置全文
     * @param locationLine location 起始行（如 {@code "location /ws/"}）
     * @return 块文本；找不到时返回空串
     */
    private String blockOf(String conf, String locationLine) {
        String[] lines = conf.split("\\R");
        StringBuilder block = new StringBuilder();
        boolean inside = false;
        int depth = 0;
        for (String line : lines) {
            if (!inside) {
                if (line.trim().startsWith(locationLine)) {
                    inside = true;
                    depth = 0;
                } else {
                    continue;
                }
            }
            block.append(line).append('\n');
            for (char c : line.toCharArray()) {
                if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                }
            }
            if (depth <= 0 && block.indexOf("{") >= 0) {
                break;
            }
        }
        return block.toString();
    }

    /* ------------------------ #17 冒烟误报（只判状态码） */

    @Test
    @DisplayName("#17 冒烟脚本必须验证响应内容，不能只判 HTTP 状态码")
    void defect17_smokeTestChecksContent() throws Exception {
        // 回退修复会让它变红：RuoYi 对未知路径也返回 200，
        // 只判状态码会把"打到错误的服务"误报为通过。
        String smoke = read("deploy/scripts/smoke_test.sh");
        assertThat(smoke)
                .as("必须有内容校验函数")
                .contains("expect_contains");
        assertThat(smoke)
                .as("必须说明为什么不能只判状态码")
                .contains("兜底");
    }

    @Test
    @DisplayName("#17 冒烟脚本五项业务验证齐全，且门户三项不得缺失（§11.6 + 拆分后补充）")
    void defect17_smokeTestHasAllStages() throws Exception {
        String smoke = read("deploy/scripts/smoke_test.sh");
        // 管理端/门户拆分后脚本从 5 项扩到 8 项（5 项业务 + 3 项门户），
        // 五项业务是 §11.6 的硬要求，门户三项是拆分后的补充，任何一项被删都要报红。
        for (int i = 1; i <= 8; i++) {
            assertThat(smoke)
                    .as("必须有第 " + i + " 项冒烟验证")
                    .contains("echo \"" + i + "/8 ");
        }
        assertThat(smoke)
                .as("门户首页必须判内容（id=app 挂载点），不能只判状态码")
                .contains("id=\\\"app\\\"");
        assertThat(smoke)
                .as("未登录访问图层接口必须断言 401")
                .contains("未登录访问 /api/gis/layer/page 返回 401");
        assertThat(smoke)
                .as("管理端接口不回归必须断言 code:200")
                .contains("/api/gis/catalog/tree");
    }
}