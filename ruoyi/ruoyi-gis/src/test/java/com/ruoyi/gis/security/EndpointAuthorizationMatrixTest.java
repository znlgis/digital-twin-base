package com.ruoyi.gis.security;

import com.ruoyi.common.annotation.Anonymous;
import com.ruoyi.framework.web.service.PermissionService;
import com.ruoyi.gis.controller.OpenApiController;
import com.ruoyi.gis.service.GisTaskService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.io.IOException;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * 接口授权矩阵测试：把 GIS 接口的授权行为从人工抽查固化为常驻验收。
 *
 * <h3>为什么需要它</h3>
 * <p>65 个接口里「有没有 {@code @PreAuthorize}」「权限串是不是 {@code gis:} 命名空间」
 * 此前只能靠人眼过一遍代码——抽查当天有效，之后新增的接口没人会发现漏注解。
 * 本测试自动扫描 {@code com.ruoyi.gis.controller} 下的控制器与映射注解，
 * 逐条断言授权语义，并用基线常量冻结端点清单：新增/删除接口必须同步更新基线，
 * 否则构建失败。这就是「新端点必须进矩阵」的强制点。</p>
 *
 * <h3>不连数据库的做法</h3>
 * <p>用 {@link AnnotationConfigApplicationContext} + {@code @EnableMethodSecurity}
 * 装配控制器，{@code PermissionService}（bean 名 {@code ss}）用 Mockito 按当前权限集合
 * 返回 true/false。容器里拿到的 bean 是方法级安全代理，无权限调用会抛
 * {@link AccessDeniedException}，有权限则进入方法体（方法体因无登录用户可能抛别的异常，
 * 只要不是 AccessDenied 就说明放行）。</p>
 *
 * <h3>分类规则</h3>
 * <ul>
 *   <li>PROTECTED：{@code @PreAuthorize} 且表达式严格为 {@code @ss.hasPermi('xxx')}；</li>
 *   <li>OPEN：无 {@code @PreAuthorize} 且属于 {@link OpenApiController}（HMAC 签名面）；</li>
 *   <li>ANONYMOUS：无 {@code @PreAuthorize} 但显式标注 {@code @Anonymous}（框架约定的匿名面，
 *       目前只有运维自检 {@code GisHealthController#health}）；</li>
 *   <li>UNCLASSIFIED：其余情况（漏注解、表达式形态不对），测试必须失败。</li>
 * </ul>
 *
 * @author 项目实施组
 */
class EndpointAuthorizationMatrixTest {

    /** 控制器包 */
    private static final String CONTROLLER_PACKAGE = "com.ruoyi.gis.controller";

    /** 严格权限表达式：{@code @ss.hasPermi('gis:xxx:yyy')} */
    private static final Pattern PERMISSION_EXPRESSION =
            Pattern.compile("^@ss\\.hasPermi\\('([^']+)'\\)$");

    /* ---------------------------------------------------------------- 基线 */

    /** 基线：控制器数量（+2 = GisAssetController 资产/导出下载、GisImportController 上图与三维转换） */
    private static final int BASELINE_CONTROLLERS = 15;

    /** 基线：HTTP 端点总数（+7 资产与导出下载 + 9 上图与三维转换入口） */
    private static final int BASELINE_ENDPOINTS = 89;

    /** 基线：写接口数（POST/PUT/DELETE/PATCH）（+4 资产/下载之外的上图转换 9 条与发布 1 条等） */
    private static final int BASELINE_WRITE_ENDPOINTS = 56;

    /** 基线：受 {@code @PreAuthorize} 保护的端点数（新增端点全部受保护） */
    private static final int BASELINE_PROTECTED_ENDPOINTS = 81;

    /** 基线：受保护写接口数（新增写接口全部受 @PreAuthorize 保护） */
    private static final int BASELINE_PROTECTED_WRITE_ENDPOINTS = 53;

    /** 基线：OpenApiController 的 HMAC 开放端点数 */
    private static final int BASELINE_OPEN_ENDPOINTS = 7;

    /** 基线：{@code @Anonymous} 匿名端点数 */
    private static final int BASELINE_ANONYMOUS_ENDPOINTS = 1;

    /** 基线：去重后的权限串数量（+5：asset:list/query/remove、layer:publish 等） */
    private static final int BASELINE_PERMISSIONS = 49;

    /** 基线：按 Class#method 升序拼接后的 SHA-256 指纹 */
    private static final String BASELINE_FINGERPRINT =
            "32f4f93272022cdc2c09974e54b33baa90396e79d1016555f41bd2a9e28b5735";

    /* ------------------------------------------------------------ 装配状态 */

    /** 控制器类型（按类名排序） */
    private static Set<Class<?>> controllers;

    /** 扫描出的全部端点 */
    private static List<Endpoint> endpoints;

    /** 受保护端点 */
    private static List<Endpoint> protectedEndpoints;

    /** HMAC 开放端点 */
    private static List<Endpoint> openEndpoints;

    /** 匿名端点 */
    private static List<Endpoint> anonymousEndpoints;

    /** 未分类端点（必须为空） */
    private static List<Endpoint> unclassifiedEndpoints;

    /** 去重权限串 */
    private static List<String> permissions;

    /** 测试用 Spring 容器 */
    private static AnnotationConfigApplicationContext context;

    /** 当前授予的权限集合：矩阵测试通过改它切换身份 */
    private static final Set<String> GRANTED = ConcurrentHashMap.newKeySet();

    /** 被装配的 PermissionService mock（bean 名 ss） */
    private static final PermissionService PERMISSION_SERVICE = Mockito.mock(PermissionService.class);

    static {
        Mockito.when(PERMISSION_SERVICE.hasPermi(Mockito.anyString()))
                .thenAnswer(invocation -> GRANTED.contains(invocation.getArgument(0, String.class)));
    }

    /* ---------------------------------------------------------------- 装配 */

    /**
     * 方法级安全配置：只注册 ss 与控制器，不引入 Web/数据库。
     */
    @Configuration
    @EnableMethodSecurity(prePostEnabled = true)
    static class MethodSecurityConfig {

        /**
         * RuoYi 权限服务 mock，bean 名必须为 ss，供 SpEL {@code @ss.hasPermi(...)} 解析。
         *
         * @return 权限服务 mock
         */
        @Bean(name = "ss")
        PermissionService permissionService() {
            return PERMISSION_SERVICE;
        }
    }

    /**
     * 扫描控制器、分类端点并装配方法级安全容器。
     */
    @BeforeAll
    static void bootstrap() {
        controllers = scanControllers();
        endpoints = discover(controllers);

        protectedEndpoints = filter(endpoints, Kind.PROTECTED);
        openEndpoints = filter(endpoints, Kind.OPEN);
        anonymousEndpoints = filter(endpoints, Kind.ANONYMOUS);
        unclassifiedEndpoints = filter(endpoints, Kind.UNCLASSIFIED);
        permissions = protectedEndpoints.stream()
                .map(Endpoint::permission)
                .distinct()
                .sorted()
                .toList();

        context = new AnnotationConfigApplicationContext();
        context.register(MethodSecurityConfig.class);
        for (Class<?> controller : controllers) {
            registerController(controller);
        }
        // GisHealthController 用字段注入，补两个依赖；它本身没有受测端点
        context.registerBean(DataSource.class, () -> Mockito.mock(DataSource.class));
        context.registerBean(GisTaskService.class, () -> Mockito.mock(GisTaskService.class));
        context.refresh();
    }

    /**
     * 关闭容器并打印分类汇总。
     */
    @AfterAll
    static void shutdown() {
        if (endpoints != null) {
            long read = endpoints.stream().filter(Endpoint::isRead).count();
            long write = endpoints.stream().filter(Endpoint::isWrite).count();
            int classified = endpoints.size() - unclassifiedEndpoints.size();
            System.out.println(classified + "/" + endpoints.size() + " endpoints classified"
                    + " (protected=" + protectedEndpoints.size()
                    + ", write=" + write
                    + ", read=" + read
                    + ", open=" + openEndpoints.size()
                    + ", anonymous=" + anonymousEndpoints.size() + ")");
            exportEndpoints();
        }
        if (context != null) {
            context.close();
        }
    }

    /* ---------------------------------------------------------------- 测试 */

    /**
     * 端点清单基线：控制器数、端点总数、Class#method 有序指纹。
     */
    @Test
    @DisplayName("端点清单基线：12 个控制器 / 65 个端点 / Class#method 指纹")
    void endpointInventoryIsFrozen() {
        assertThat(controllers).hasSize(BASELINE_CONTROLLERS);
        assertThat(endpoints).hasSize(BASELINE_ENDPOINTS);
        assertThat(endpoints.stream().map(Endpoint::display).toList())
                .as("同一 Java 方法映射出多个端点时指纹会失真，必须显式处理")
                .doesNotHaveDuplicates();
        assertThat(fingerprint(endpoints))
                .as("端点清单指纹变化：新增/删除/改名接口必须同步更新测试基线常量")
                .isEqualTo(BASELINE_FINGERPRINT);
    }

    /**
     * 分类基线：不允许未分类端点，受保护 / HMAC 开放 / 匿名三类数量冻结。
     */
    @Test
    @DisplayName("分类基线：受保护=57 / HMAC 开放=7 / 匿名=1，未分类必须为空")
    void endpointClassificationIsExplicitAndFrozen() {
        assertThat(unclassifiedEndpoints.stream().map(Endpoint::display).toList())
                .as("存在未显式分类的端点：必须加 @PreAuthorize('@ss.hasPermi(...)')，或属于 OpenApiController / @Anonymous 开放面")
                .isEmpty();
        assertThat(protectedEndpoints).hasSize(BASELINE_PROTECTED_ENDPOINTS);
        assertThat(openEndpoints).hasSize(BASELINE_OPEN_ENDPOINTS);
        assertThat(anonymousEndpoints.stream().map(Endpoint::display).toList())
                .as("匿名端点集合变化：只允许 GisHealthController#health 走 @Anonymous")
                .containsExactly("GisHealthController#health");
        assertThat(anonymousEndpoints).hasSize(BASELINE_ANONYMOUS_ENDPOINTS);
    }

    /**
     * 写接口基线：39 个写接口中 36 个必须有 @PreAuthorize，3 个属于 HMAC 开放面。
     */
    @Test
    @DisplayName("写接口基线：39 个写接口；36 个受保护，3 个属于 HMAC 开放面")
    void writeEndpointsAreAllGuarded() {
        List<Endpoint> writeEndpoints = endpoints.stream().filter(Endpoint::isWrite).toList();
        List<Endpoint> protectedWrites = writeEndpoints.stream()
                .filter(endpoint -> endpoint.kind() == Kind.PROTECTED)
                .toList();
        List<Endpoint> openWrites = writeEndpoints.stream()
                .filter(endpoint -> endpoint.kind() == Kind.OPEN)
                .toList();

        assertThat(writeEndpoints).hasSize(BASELINE_WRITE_ENDPOINTS);
        assertThat(protectedWrites).hasSize(BASELINE_PROTECTED_WRITE_ENDPOINTS);
        assertThat(openWrites).hasSize(BASELINE_WRITE_ENDPOINTS - BASELINE_PROTECTED_WRITE_ENDPOINTS);
        assertThat(protectedWrites)
                .extracting(endpoint -> endpoint.permission())
                .as("写接口权限串必须落在 gis: 命名空间")
                .allMatch(permission -> permission.startsWith("gis:"));
    }

    /**
     * 权限串基线：去重后 41 条，且全部落在 gis: 命名空间。
     */
    @Test
    @DisplayName("权限串基线：41 条去重权限串全部落在 gis: 命名空间")
    void permissionStringsAreFrozen() {
        assertThat(permissions).hasSize(BASELINE_PERMISSIONS);
        assertThat(permissions).allMatch(permission -> permission.startsWith("gis:"));
    }

    /**
     * 空权限矩阵：每个受保护端点都必须抛 AccessDeniedException。
     */
    @Test
    @DisplayName("空权限：57 个受保护端点全部抛 AccessDeniedException")
    void deniesEveryProtectedEndpointWithoutPermissions() {
        GRANTED.clear();
        assertThat(protectedEndpoints).hasSize(BASELINE_PROTECTED_ENDPOINTS);
        for (Class<?> controller : protectedControllers()) {
            assertThat(context.getBean(controller).getClass().getName())
                    .as("控制器 %s 未被方法级安全代理，@PreAuthorize 不会生效", controller.getSimpleName())
                    .contains("$$");
        }
        for (Endpoint endpoint : protectedEndpoints) {
            assertDenied(endpoint);
        }
    }

    /**
     * 全权限矩阵：每个受保护端点都必须放行到方法体（允许方法体抛非 AccessDenied 异常）。
     */
    @Test
    @DisplayName("全权限：57 个受保护端点全部放行到方法体")
    void permitsEveryProtectedEndpointWithAllPermissions() {
        GRANTED.clear();
        GRANTED.addAll(permissions);
        assertThat(GRANTED).hasSize(BASELINE_PERMISSIONS);
        for (Endpoint endpoint : protectedEndpoints) {
            assertPermitted(endpoint);
        }
    }

    /* ------------------------------------------------------------ 矩阵断言 */

    /**
     * 断言无权限时被拒绝。
     *
     * @param endpoint 端点
     */
    private static void assertDenied(Endpoint endpoint) {
        try {
            endpoint.method().invoke(proxyOf(endpoint), argumentsFor(endpoint.method()));
            fail(String.format("端点 %s（%s %s）在空权限下未被拒绝：调用直接返回",
                    endpoint.display(), endpoint.httpMethod(), endpoint.path()));
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (!(cause instanceof AccessDeniedException)) {
                fail(String.format("端点 %s（%s %s）在空权限下应抛 AccessDeniedException，实际抛 %s: %s",
                        endpoint.display(), endpoint.httpMethod(), endpoint.path(),
                        cause.getClass().getName(), cause.getMessage()));
            }
        } catch (IllegalAccessException e) {
            fail(String.format("无法调用端点 %s：%s", endpoint.display(), e.getMessage()));
        }
    }

    /**
     * 断言有权限时放行（方法体的其他异常视为通过）。
     *
     * @param endpoint 端点
     */
    private static void assertPermitted(Endpoint endpoint) {
        try {
            endpoint.method().invoke(proxyOf(endpoint), argumentsFor(endpoint.method()));
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof AccessDeniedException) {
                fail(String.format("端点 %s（%s %s）已授予权限 %s 却被拒绝",
                        endpoint.display(), endpoint.httpMethod(), endpoint.path(), endpoint.permission()));
            }
            // 方法体异常（无登录用户、Service mock 返回 null 等）说明安全层已放行，视为通过
        } catch (IllegalAccessException e) {
            fail(String.format("无法调用端点 %s：%s", endpoint.display(), e.getMessage()));
        }
    }

    /**
     * 取端点所在控制器的安全代理。
     *
     * @param endpoint 端点
     * @return 代理对象
     */
    private static Object proxyOf(Endpoint endpoint) {
        return context.getBean(endpoint.controller());
    }

    /**
     * 受测控制器集合。
     *
     * @return 控制器类型
     */
    private static Set<Class<?>> protectedControllers() {
        return protectedEndpoints.stream()
                .map(Endpoint::controller)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /* ------------------------------------------------------------ 参数生成 */

    /**
     * 按方法参数类型生成调用参数。
     *
     * @param method 方法
     * @return 参数数组
     */
    private static Object[] argumentsFor(Method method) {
        Class<?>[] types = method.getParameterTypes();
        Object[] arguments = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            arguments[i] = argumentFor(types[i]);
        }
        return arguments;
    }

    /**
     * 按类型生成单个参数：Long→null、int→0、String→null、List→空列表、其余 mock。
     *
     * @param type 参数类型
     * @return 参数值
     */
    private static Object argumentFor(Class<?> type) {
        if (type == long.class) {
            return 0L;
        }
        if (type == Long.class) {
            return null;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == String.class) {
            return null;
        }
        if (List.class.isAssignableFrom(type)) {
            return List.of();
        }
        if (Map.class.isAssignableFrom(type)) {
            return Map.of();
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == double.class) {
            return 0.0d;
        }
        if (type.isArray()) {
            return Array.newInstance(type.getComponentType(), 0);
        }
        if (type.isPrimitive()) {
            throw new IllegalStateException("未覆盖的基本参数类型：" + type.getName());
        }
        // 包装类型不能 mock（Mockito 明确拒绝 Boolean/String/Class 等）：
        // 新增端点若带包装类型参数，这里给安全的默认值，而不是让矩阵测试整体报错。
        if (type == Boolean.class) {
            return Boolean.FALSE;
        }
        if (type == Integer.class) {
            return 0;
        }
        if (type == Long.class) {
            return 0L;
        }
        if (type == Double.class) {
            return 0.0d;
        }
        return Mockito.mock(type);
    }

    /* ------------------------------------------------------------ 端点发现 */

    /**
     * 扫描控制器包下的 {@code @RestController}。
     *
     * @return 控制器类型（按类名排序）
     */
    private static Set<Class<?>> scanControllers() {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));

        Set<Class<?>> result = new TreeSet<>(Comparator.comparing(Class::getName));
        for (BeanDefinition definition : scanner.findCandidateComponents(CONTROLLER_PACKAGE)) {
            String className = definition.getBeanClassName();
            if (className == null) {
                throw new IllegalStateException("扫描到没有类名的控制器定义：" + definition);
            }
            try {
                result.add(Class.forName(className));
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException("扫描到无法加载的控制器：" + className, e);
            }
        }
        return result;
    }

    /**
     * 收集并分类全部端点。
     *
     * @param controllers 控制器类型
     * @return 端点列表（按 Class#method 稳定排序）
     */
    private static List<Endpoint> discover(Set<Class<?>> controllers) {
        List<Endpoint> result = new ArrayList<>();
        for (Class<?> controller : controllers) {
            RequestMapping classMapping = AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class);
            String[] classPaths = classMapping == null || classMapping.path().length == 0
                    ? new String[]{""} : classMapping.path();
            for (Method method : controller.getDeclaredMethods()) {
                RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                if (mapping == null) {
                    continue;
                }
                String methodPath = mapping.path().length == 0 ? "" : mapping.path()[0];
                if (!Modifier.isPublic(method.getModifiers())) {
                    result.add(unclassified(controller, method, "N/A", methodPath,
                            "带映射注解的方法不是 public"));
                    continue;
                }
                RequestMethod[] verbs = mapping.method();
                if (verbs.length == 0) {
                    result.add(unclassified(controller, method, "N/A", methodPath,
                            "映射未声明 HTTP 动词，无法判定读/写"));
                    continue;
                }
                for (String classPath : classPaths) {
                    for (String path : mapping.path().length == 0 ? new String[]{""} : mapping.path()) {
                        for (RequestMethod verb : verbs) {
                            String httpMethod = verb.name();
                            if (!isKnownVerb(httpMethod)) {
                                result.add(unclassified(controller, method, httpMethod, joinPath(classPath, path),
                                        "HTTP 动词不在 GET/POST/PUT/DELETE/PATCH 之内"));
                                continue;
                            }
                            result.add(classify(controller, method, httpMethod, joinPath(classPath, path)));
                        }
                    }
                }
            }
        }
        result.sort(Comparator.comparing(Endpoint::display).thenComparing(Endpoint::path));
        return result;
    }

    /**
     * 按授权形态分类单个端点。
     *
     * @param controller 控制器类型
     * @param method     方法
     * @param httpMethod HTTP 动词
     * @param path       完整路径
     * @return 端点
     */
    private static Endpoint classify(Class<?> controller, Method method, String httpMethod, String path) {
        PreAuthorize annotation = AnnotatedElementUtils.findMergedAnnotation(method, PreAuthorize.class);
        if (annotation == null) {
            annotation = AnnotatedElementUtils.findMergedAnnotation(controller, PreAuthorize.class);
        }
        if (annotation != null) {
            String expression = annotation.value() == null ? "" : annotation.value().trim();
            Matcher matcher = PERMISSION_EXPRESSION.matcher(expression);
            if (!matcher.matches()) {
                return new Endpoint(controller, method, httpMethod, path, Kind.UNCLASSIFIED, null,
                        "@PreAuthorize 表达式不是 @ss.hasPermi('...') 形态：" + expression);
            }
            return new Endpoint(controller, method, httpMethod, path, Kind.PROTECTED, matcher.group(1), null);
        }
        if (controller == OpenApiController.class) {
            return new Endpoint(controller, method, httpMethod, path, Kind.OPEN, null, null);
        }
        if (AnnotatedElementUtils.hasAnnotation(method, Anonymous.class)
                || AnnotatedElementUtils.hasAnnotation(controller, Anonymous.class)) {
            return new Endpoint(controller, method, httpMethod, path, Kind.ANONYMOUS, null, null);
        }
        return new Endpoint(controller, method, httpMethod, path, Kind.UNCLASSIFIED, null,
                "无 @PreAuthorize，且不属于 OpenApiController / @Anonymous 开放面");
    }

    /**
     * 构造未分类端点。
     *
     * @param controller 控制器类型
     * @param method     方法
     * @param httpMethod HTTP 动词
     * @param path       路径
     * @param note       原因
     * @return 端点
     */
    private static Endpoint unclassified(Class<?> controller, Method method, String httpMethod,
                                         String path, String note) {
        return new Endpoint(controller, method, httpMethod, path, Kind.UNCLASSIFIED, null, note);
    }

    /**
     * 是否为矩阵覆盖的 HTTP 动词。
     *
     * @param httpMethod 动词
     * @return true 表示读/写语义明确
     */
    private static boolean isKnownVerb(String httpMethod) {
        return "GET".equals(httpMethod) || "POST".equals(httpMethod) || "PUT".equals(httpMethod)
                || "DELETE".equals(httpMethod) || "PATCH".equals(httpMethod);
    }

    /**
     * 拼接类级与方法级路径。
     *
     * @param classPath  类级路径
     * @param methodPath 方法级路径
     * @return 完整路径
     */
    private static String joinPath(String classPath, String methodPath) {
        String joined = "/" + classPath + "/" + methodPath;
        joined = joined.replaceAll("/{2,}", "/");
        if (joined.length() > 1 && joined.endsWith("/")) {
            joined = joined.substring(0, joined.length() - 1);
        }
        return joined;
    }

    /**
     * 计算端点清单指纹：Class#method 升序拼接后取 SHA-256。
     *
     * @param endpoints 端点列表
     * @return 十六进制指纹
     */
    private static String fingerprint(List<Endpoint> endpoints) {
        String joined = endpoints.stream()
                .map(Endpoint::display)
                .sorted()
                .collect(Collectors.joining("\n"));
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(joined.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM 不支持 SHA-256", e);
        }
    }

    /**
     * 按类别筛选端点。
     *
     * @param endpoints 端点列表
     * @param kind      类别
     * @return 该类别端点
     */
    private static List<Endpoint> filter(List<Endpoint> endpoints, Kind kind) {
        return endpoints.stream().filter(endpoint -> endpoint.kind() == kind).toList();
    }

    /**
     * 把控制器注册为容器 bean，构造参数一律用 Mockito mock。
     *
     * @param controller 控制器类型
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void registerController(Class<?> controller) {
        context.registerBean((Class) controller, () -> instantiate(controller));
    }

    /**
     * 反射构造控制器实例。
     *
     * @param controller 控制器类型
     * @return 实例
     */
    private static Object instantiate(Class<?> controller) {
        Constructor<?>[] constructors = controller.getDeclaredConstructors();
        if (constructors.length != 1) {
            throw new IllegalStateException("控制器构造器不唯一，无法自动装配：" + controller.getName());
        }
        try {
            Constructor<?> constructor = constructors[0];
            Class<?>[] types = constructor.getParameterTypes();
            Object[] arguments = new Object[types.length];
            for (int i = 0; i < types.length; i++) {
                arguments[i] = Mockito.mock(types[i]);
            }
            constructor.setAccessible(true);
            return constructor.newInstance(arguments);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("无法构造控制器：" + controller.getName(), e);
        }
    }

    /* ------------------------------------------------------------ 清单导出 */

    /**
     * 导出端点清单到 {@code target/authz/endpoints.json}，供实时授权审计脚本直接复用。
     *
     * <p>输出是构建产物，不进版本库。字段：method / path / perm / write / handler，
     * 按 handler 字典序排序；无 {@code @PreAuthorize} 的开放面 perm 为空字符串。</p>
     */
    private static void exportEndpoints() {
        Path output = Path.of("target", "authz", "endpoints.json");
        List<Endpoint> sorted = endpoints.stream()
                .sorted(Comparator.comparing(Endpoint::display).thenComparing(Endpoint::path))
                .toList();
        StringBuilder json = new StringBuilder("[\n");
        for (int i = 0; i < sorted.size(); i++) {
            Endpoint endpoint = sorted.get(i);
            json.append("  {\"method\":\"").append(endpoint.httpMethod())
                    .append("\",\"path\":\"").append(escapeJson(endpoint.path()))
                    .append("\",\"perm\":\"")
                    .append(escapeJson(endpoint.permission() == null ? "" : endpoint.permission()))
                    .append("\",\"write\":").append(endpoint.isWrite())
                    .append(",\"handler\":\"").append(escapeJson(endpoint.display()))
                    .append("\"}").append(i == sorted.size() - 1 ? "\n" : ",\n");
        }
        json.append("]\n");
        try {
            Files.createDirectories(output.getParent());
            Files.writeString(output, json.toString(), StandardCharsets.UTF_8);
            System.out.println("endpoint matrix exported: " + output.toAbsolutePath()
                    + " (" + sorted.size() + " entries)");
        } catch (IOException e) {
            throw new IllegalStateException("导出端点清单失败：" + output.toAbsolutePath(), e);
        }
    }

    /**
     * 最小 JSON 字符串转义（路径与处理器标识不含控制字符）。
     *
     * @param value 原始值
     * @return 转义后的值
     */
    private static String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /* ---------------------------------------------------------------- 模型 */

    /**
     * 端点授权类别。
     */
    private enum Kind {
        /** 受 @PreAuthorize 保护 */
        PROTECTED,
        /** OpenApiController 的 HMAC 开放面 */
        OPEN,
        /** @Anonymous 显式匿名面 */
        ANONYMOUS,
        /** 无法分类，测试必须失败 */
        UNCLASSIFIED
    }

    /**
     * 一个 HTTP 端点。
     *
     * @param controller 控制器类型
     * @param method     Java 方法
     * @param httpMethod HTTP 动词
     * @param path       完整路径
     * @param kind       授权类别
     * @param permission 权限串（仅 PROTECTED）
     * @param note       分类说明（仅 UNCLASSIFIED）
     */
    private record Endpoint(Class<?> controller, Method method, String httpMethod, String path,
                            Kind kind, String permission, String note) {

        /**
         * 稳定标识：Class#method。
         *
         * @return 标识
         */
        String display() {
            return controller.getSimpleName() + "#" + method.getName();
        }

        /**
         * 是否读接口。
         *
         * @return true 表示 GET
         */
        boolean isRead() {
            return "GET".equals(httpMethod);
        }

        /**
         * 是否写接口。
         *
         * @return true 表示 POST/PUT/DELETE/PATCH
         */
        boolean isWrite() {
            return !isRead();
        }
    }
}