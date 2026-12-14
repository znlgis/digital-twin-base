package com.ruoyi.emg.security;

import com.ruoyi.framework.web.service.PermissionService;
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

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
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
 * 业务接口授权矩阵：把 {@code com.ruoyi.emg.controller} 下 8 个控制器的授权行为
 * 从人工抽查固化为常驻验收（与 GIS 侧 {@code EndpointAuthorizationMatrixTest} 同构）。
 *
 * <h3>为什么需要单独一份</h3>
 * <p>GIS 侧矩阵只扫 {@code com.ruoyi.gis.controller}（89 个端点），而业务侧有 70 个端点
 * 从未进入方法级安全测试。此前 70 个端点的「都加了 @PreAuthorize」只被静态脚本数过，
 * 没有任何断言真正走过 Spring Security 代理。本测试补上这一块。</p>
 *
 * <p>分类口径与 GIS 侧一致：PROTECTED（{@code @PreAuthorize('@ss.hasPermi(...)')}）、
 * UNCLASSIFIED（其余情况，必须为空）。业务侧没有 HMAC 开放面，也没有 @Anonymous 端点。</p>
 *
 * @author 项目实施组
 */
class EmgEndpointAuthorizationMatrixTest {

    private static final String CONTROLLER_PACKAGE = "com.ruoyi.emg.controller";
    private static final Pattern PERMISSION_EXPRESSION =
            Pattern.compile("^@ss\\.hasPermi\\('([^']+)'\\)$");

    /* 基线常量：与 rest-contract 静态指纹（scripts/invariants/baselines/rest-contract.json）一致 */
    private static final int BASELINE_CONTROLLERS = 8;
    private static final int BASELINE_ENDPOINTS = 70;
    private static final int BASELINE_WRITE_ENDPOINTS = 42;
    private static final int BASELINE_PROTECTED_ENDPOINTS = 70;
    private static final int BASELINE_PROTECTED_WRITE_ENDPOINTS = 42;
    private static final int BASELINE_PERMISSIONS = 42;
    private static final String BASELINE_FINGERPRINT =
            "d2733f34ca14d4d646561bfca866f81be6ee3b9ede5e5f2e8ffd43ecfefefebb";

    private static Set<Class<?>> controllers;
    private static List<Endpoint> endpoints;
    private static List<Endpoint> protectedEndpoints;
    private static List<Endpoint> unclassifiedEndpoints;
    private static List<String> permissions;
    private static AnnotationConfigApplicationContext context;

    private static final Set<String> GRANTED = ConcurrentHashMap.newKeySet();
    private static final PermissionService PERMISSION_SERVICE = Mockito.mock(PermissionService.class);

    static {
        Mockito.when(PERMISSION_SERVICE.hasPermi(Mockito.anyString()))
                .thenAnswer(invocation -> GRANTED.contains(invocation.getArgument(0, String.class)));
    }

    @Configuration
    @EnableMethodSecurity(prePostEnabled = true)
    static class MethodSecurityConfig {
        @Bean(name = "ss")
        PermissionService permissionService() {
            return PERMISSION_SERVICE;
        }
    }

    @BeforeAll
    static void bootstrap() {
        controllers = scanControllers();
        endpoints = discover(controllers);
        protectedEndpoints = endpoints.stream().filter(e -> e.kind() == Kind.PROTECTED).toList();
        unclassifiedEndpoints = endpoints.stream().filter(e -> e.kind() == Kind.UNCLASSIFIED).toList();
        permissions = protectedEndpoints.stream().map(Endpoint::permission).distinct().sorted().toList();

        context = new AnnotationConfigApplicationContext();
        context.register(MethodSecurityConfig.class);
        for (Class<?> controller : controllers) {
            registerController(controller);
        }
        context.refresh();
    }

    @AfterAll
    static void shutdown() {
        if (endpoints != null) {
            System.out.println("emg endpoints: " + endpoints.size() + ", protected=" + protectedEndpoints.size()
                    + ", write=" + endpoints.stream().filter(Endpoint::isWrite).count()
                    + ", unclassified=" + unclassifiedEndpoints.size());
            exportEndpoints();
        }
        if (context != null) context.close();
    }

    @Test
    @DisplayName("emg 端点清单基线：8 个控制器 / 70 个端点 / Class#method 指纹")
    void endpointInventoryIsFrozen() {
        assertThat(controllers).hasSize(BASELINE_CONTROLLERS);
        assertThat(endpoints).hasSize(BASELINE_ENDPOINTS);
        assertThat(endpoints.stream().map(Endpoint::display).toList()).doesNotHaveDuplicates();
        assertThat(fingerprint(endpoints)).isEqualTo(BASELINE_FINGERPRINT);
    }

    @Test
    @DisplayName("emg 分类基线：70 个端点全部受 @PreAuthorize 保护，未分类为空")
    void endpointClassificationIsExplicitAndFrozen() {
        assertThat(unclassifiedEndpoints.stream().map(Endpoint::display).toList())
                .as("存在未显式分类的端点：必须加 @PreAuthorize('@ss.hasPermi(\'emg:...\')')")
                .isEmpty();
        assertThat(protectedEndpoints).hasSize(BASELINE_PROTECTED_ENDPOINTS);
    }

    @Test
    @DisplayName("emg 写接口全部受保护：42 个写接口都落在 emg: 命名空间")
    void writeEndpointsAreAllGuarded() {
        List<Endpoint> writeEndpoints = endpoints.stream().filter(Endpoint::isWrite).toList();
        List<Endpoint> protectedWrites = writeEndpoints.stream()
                .filter(e -> e.kind() == Kind.PROTECTED).toList();
        assertThat(writeEndpoints).hasSize(BASELINE_WRITE_ENDPOINTS);
        assertThat(protectedWrites).hasSize(BASELINE_PROTECTED_WRITE_ENDPOINTS);
        assertThat(protectedWrites).extracting(Endpoint::permission).allMatch(p -> p.startsWith("emg:"));
    }

    @Test
    @DisplayName("emg 权限串基线：42 条去重权限串都在 emg: 命名空间")
    void permissionStringsAreFrozen() {
        assertThat(permissions).hasSize(BASELINE_PERMISSIONS);
        assertThat(permissions).allMatch(p -> p.startsWith("emg:"));
    }

    @Test
    @DisplayName("emg 空权限矩阵：70 个受保护端点全部抛 AccessDeniedException")
    void deniesEveryProtectedEndpointWithoutPermissions() {
        GRANTED.clear();
        assertThat(protectedEndpoints).hasSize(BASELINE_PROTECTED_ENDPOINTS);
        for (Class<?> controller : protectedEndpoints.stream().map(Endpoint::controller)
                .collect(Collectors.toCollection(LinkedHashSet::new))) {
            assertThat(context.getBean(controller).getClass().getName())
                    .as("控制器 %s 未被方法级安全代理，@PreAuthorize 不会生效", controller.getSimpleName())
                    .contains("$$");
        }
        for (Endpoint endpoint : protectedEndpoints) {
            assertDenied(endpoint);
        }
    }

    @Test
    @DisplayName("emg 全权限矩阵：70 个受保护端点全部放行到方法体")
    void permitsEveryProtectedEndpointWithAllPermissions() {
        GRANTED.clear();
        GRANTED.addAll(permissions);
        assertThat(GRANTED).hasSize(BASELINE_PERMISSIONS);
        for (Endpoint endpoint : protectedEndpoints) {
            assertPermitted(endpoint);
        }
    }

    private static void assertDenied(Endpoint endpoint) {
        try {
            endpoint.method().invoke(context.getBean(endpoint.controller()), argumentsFor(endpoint.method()));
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
            fail("无法调用端点 " + endpoint.display() + "：" + e.getMessage());
        }
    }

    private static void assertPermitted(Endpoint endpoint) {
        try {
            endpoint.method().invoke(context.getBean(endpoint.controller()), argumentsFor(endpoint.method()));
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof AccessDeniedException) {
                fail(String.format("端点 %s（%s %s）已授予权限 %s 却被拒绝",
                        endpoint.display(), endpoint.httpMethod(), endpoint.path(), endpoint.permission()));
            }
            // 方法体里的其它异常（无登录用户等）说明安全层已放行，视为通过
        } catch (IllegalAccessException e) {
            fail("无法调用端点 " + endpoint.display() + "：" + e.getMessage());
        }
    }

    private static Object[] argumentsFor(Method method) {
        Class<?>[] types = method.getParameterTypes();
        Object[] arguments = new Object[types.length];
        for (int i = 0; i < types.length; i++) arguments[i] = argumentFor(types[i]);
        return arguments;
    }

    private static Object argumentFor(Class<?> type) {
        if (type == long.class || type == Long.class) return 0L;
        if (type == int.class || type == Integer.class) return 0;
        if (type == boolean.class || type == Boolean.class) return false;
        if (type == double.class || type == Double.class) return 0.0d;
        if (type == String.class) return null;
        if (List.class.isAssignableFrom(type)) return List.of();
        if (Map.class.isAssignableFrom(type)) return Map.of();
        if (type.isArray()) return Array.newInstance(type.getComponentType(), 0);
        if (type.isPrimitive()) throw new IllegalStateException("未覆盖的基本参数类型：" + type.getName());
        return Mockito.mock(type);
    }

    private static Set<Class<?>> scanControllers() {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        Set<Class<?>> result = new TreeSet<>(Comparator.comparing(Class::getName));
        for (BeanDefinition definition : scanner.findCandidateComponents(CONTROLLER_PACKAGE)) {
            try {
                result.add(Class.forName(definition.getBeanClassName()));
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException("无法加载控制器：" + definition.getBeanClassName(), e);
            }
        }
        return result;
    }

    private static List<Endpoint> discover(Set<Class<?>> controllers) {
        List<Endpoint> result = new ArrayList<>();
        for (Class<?> controller : controllers) {
            RequestMapping classMapping = AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class);
            String[] classPaths = classMapping == null || classMapping.path().length == 0
                    ? new String[]{""} : classMapping.path();
            for (Method method : controller.getDeclaredMethods()) {
                RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                if (mapping == null) continue;
                if (!Modifier.isPublic(method.getModifiers())) {
                    result.add(unclassified(controller, method, "N/A", "", "映射方法不是 public"));
                    continue;
                }
                RequestMethod[] verbs = mapping.method();
                if (verbs.length == 0) {
                    result.add(unclassified(controller, method, "N/A", "", "映射未声明 HTTP 动词"));
                    continue;
                }
                for (String classPath : classPaths) {
                    for (String path : mapping.path().length == 0 ? new String[]{""} : mapping.path()) {
                        for (RequestMethod verb : verbs) {
                            result.add(classify(controller, method, verb.name(), joinPath(classPath, path)));
                        }
                    }
                }
            }
        }
        result.sort(Comparator.comparing(Endpoint::display).thenComparing(Endpoint::path));
        return result;
    }

    private static Endpoint classify(Class<?> controller, Method method, String httpMethod, String path) {
        PreAuthorize annotation = AnnotatedElementUtils.findMergedAnnotation(method, PreAuthorize.class);
        if (annotation == null) annotation = AnnotatedElementUtils.findMergedAnnotation(controller, PreAuthorize.class);
        if (annotation == null) {
            return new Endpoint(controller, method, httpMethod, path, Kind.UNCLASSIFIED, null);
        }
        Matcher matcher = PERMISSION_EXPRESSION.matcher(annotation.value() == null ? "" : annotation.value().trim());
        if (!matcher.matches()) {
            return new Endpoint(controller, method, httpMethod, path, Kind.UNCLASSIFIED, null);
        }
        return new Endpoint(controller, method, httpMethod, path, Kind.PROTECTED, matcher.group(1));
    }

    private static Endpoint unclassified(Class<?> controller, Method method, String httpMethod, String path, String note) {
        return new Endpoint(controller, method, httpMethod, path, Kind.UNCLASSIFIED, null);
    }

    private static String joinPath(String classPath, String methodPath) {
        String joined = ("/" + classPath + "/" + methodPath).replaceAll("/{2,}", "/");
        return joined.length() > 1 && joined.endsWith("/") ? joined.substring(0, joined.length() - 1) : joined;
    }

    private static String fingerprint(List<Endpoint> endpoints) {
        String joined = endpoints.stream().map(Endpoint::display).sorted().collect(Collectors.joining("\n"));
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(joined.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void registerController(Class<?> controller) {
        context.registerBean((Class) controller, () -> instantiate(controller));
    }

    private static Object instantiate(Class<?> controller) {
        Constructor<?>[] constructors = controller.getDeclaredConstructors();
        if (constructors.length != 1) throw new IllegalStateException("控制器构造器不唯一：" + controller.getName());
        try {
            Constructor<?> constructor = constructors[0];
            Class<?>[] types = constructor.getParameterTypes();
            Object[] arguments = new Object[types.length];
            for (int i = 0; i < types.length; i++) arguments[i] = Mockito.mock(types[i]);
            constructor.setAccessible(true);
            return constructor.newInstance(arguments);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("无法构造控制器：" + controller.getName(), e);
        }
    }

    private static void exportEndpoints() {
        Path output = Path.of("target", "authz", "emg-endpoints.json");
        List<Endpoint> sorted = endpoints.stream()
                .sorted(Comparator.comparing(Endpoint::display).thenComparing(Endpoint::path)).toList();
        StringBuilder json = new StringBuilder("[\n");
        for (int i = 0; i < sorted.size(); i++) {
            Endpoint e = sorted.get(i);
            json.append("  {\"method\":\"").append(e.httpMethod()).append("\",\"path\":\"").append(e.path())
                    .append("\",\"perm\":\"").append(e.permission() == null ? "" : e.permission())
                    .append("\",\"handler\":\"").append(e.display()).append("\"}")
                    .append(i == sorted.size() - 1 ? "\n" : ",\n");
        }
        json.append("]\n");
        try {
            Files.createDirectories(output.getParent());
            Files.writeString(output, json.toString(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("导出 emg 端点清单失败", e);
        }
    }

    private enum Kind { PROTECTED, UNCLASSIFIED }

    private record Endpoint(Class<?> controller, Method method, String httpMethod, String path,
                            Kind kind, String permission) {
        String display() {
            return controller.getSimpleName() + "#" + method.getName();
        }
        boolean isWrite() {
            return !"GET".equals(httpMethod);
        }
    }
}
