package com.ruoyi.gis.open;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 开放接口鉴权拦截器（WBS-P403 / §6.12 + §6.13）。
 *
 * <p>拦截 {@code /api/open/v1/**}，依次执行：</p>
 * <ol>
 *   <li><b>签名校验</b>（四条规则由 {@link OpenApiSignatureService} 完成）
 *       —— 例外：{@code /auth/token} 本身是换取令牌的入口，不需要令牌但要签名</li>
 *   <li><b>接口授权</b>（appKey 是否被授权访问该 scopes，3002）</li>
 *   <li><b>限流</b>（默认 100 QPS/应用，超限 429 + 1011）</li>
 * </ol>
 *
 * <h3>限流实现说明</h3>
 * 用滑动窗口计数（每应用一个时间戳队列）。单实例够用；
 * 多副本时需改 Redis 计数器（§6.13 提到限流按应用与接口双维度计数）。
 * 本类注释明确这个限制，不假装支持分布式。
 *
 * @author 项目实施组
 */
@Component
public class OpenApiInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(OpenApiInterceptor.class);

    /** 默认 QPS 上限（§6.12） */
    private static final int DEFAULT_QPS = 100;

    private final OpenApiSignatureService signatureService;
    private final OpenApiAppService appService;

    /** 每应用的请求时间戳队列（滑动窗口，1 秒） */
    private final ConcurrentHashMap<String, Deque<Long>> rateWindows = new ConcurrentHashMap<>();

    public OpenApiInterceptor(OpenApiSignatureService signatureService,
                              OpenApiAppService appService) {
        this.signatureService = signatureService;
        this.appService = appService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String path = request.getRequestURI();
        String method = request.getMethod();
        String appKey = request.getHeader("X-App-Key");
        String timestamp = request.getHeader("X-Timestamp");
        String nonce = request.getHeader("X-Nonce");
        String signature = request.getHeader("X-Signature");

        try {
            // 1) 取请求体（用于签名；需缓存，故用 RequestBodyCachingFilter 包装）
            String body = bodyOf(request);
            // 2) 规范化 query
            Map<String, String[]> qp = request.getParameterMap();
            String sortedQuery = signatureService.canonicalQuery(qp);

            // 3) 签名校验（§6.12 四条规则）
            signatureService.verify(method, path, sortedQuery, body,
                    appKey, timestamp, nonce, signature);

            // 4) 应用有效性 + 接口授权
            OpenApiApp app = appService.findEnabled(appKey);
            if (app == null) {
                throw new GisBizException(GisErrorCode.APP_SIGNATURE_INVALID, "应用不存在或已停用");
            }
            String requiredScope = scopeOf(method, path);
            signatureService.assertScopeAuthorized(app.getAllowedScopes(), requiredScope);

            // 5) 限流（§6.12：默认 100 QPS/应用，超限 429）
            int limit = app.getQpsLimit() == null || app.getQpsLimit() <= 0
                    ? DEFAULT_QPS : app.getQpsLimit();
            if (!allow(appKey, limit)) {
                throw new GisBizException(GisErrorCode.RATE_LIMITED,
                        "请求过于频繁（限制 " + limit + " QPS）");
            }
            return true;
        } catch (GisBizException e) {
            writeError(response, e);
            return false;
        }
    }

    /**
     * 取请求体（由包装过的 request 提供缓存能力）。
     *
     * @param request 请求
     * @return 请求体
     */
    private String bodyOf(HttpServletRequest request) {
        if (request instanceof BodyCachingRequestWrapper w) {
            return w.getCachedBody();
        }
        // RuoYi 自带的 RepeatableFilter 会把 request 包装成 RepeatedlyRequestWrapper，
        // 其 body 缓存在私有字段里。签名校验必须读到<b>原始请求体</b>，
        // 否则带 body 的请求全部验签失败（实测踩到：空 body 能过，带 body 全 3006）。
        if (request instanceof com.ruoyi.common.filter.RepeatedlyRequestWrapper w2) {
            try {
                java.lang.reflect.Field f = com.ruoyi.common.filter.RepeatedlyRequestWrapper.class
                        .getDeclaredField("body");
                f.setAccessible(true);
                Object v = f.get(w2);
                if (v instanceof byte[] bytes) {
                    return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
                }
            } catch (ReflectiveOperationException ex) {
                log.warn("读取请求体失败（签名可能不通过）：{}", ex.getMessage());
            }
        }
        // 未包装：尝试直接读（GET 无 body 属正常）
        return "";
    }

    /**
     * 路径 + 方法 → 所需权限串（§6.12 表：API-901~906）。
     *
     * @param method HTTP 方法（区分任务创建与任务查询）
     * @param path   路径
     * @return 权限串
     */
    String scopeOf(String method, String path) {
        // 服务端实际路径是 /open/v1/**（nginx 已剥掉 /api 前缀）
        if (path.startsWith("/open/v1/auth/token")) return "open:auth";
        if (path.startsWith("/open/v1/layers") && path.contains("/features")) {
            return "open:feature:list";
        }
        if (path.startsWith("/open/v1/layers")) return "open:layer:list";
        if (path.startsWith("/open/v1/spatial")) return "open:spatial:query";
        if (path.startsWith("/open/v1/tasks")) {
            // 任务创建与任务查询是不同权限串，必须按方法区分
            return "POST".equalsIgnoreCase(method) ? "open:task:add" : "open:task:query";
        }
        return "open:unknown";
    }

    /**
     * 滑动窗口限流。
     *
     * @param appKey 应用
     * @param qps    上限
     * @return true 表示允许
     */
    boolean allow(String appKey, int qps) {
        long now = System.currentTimeMillis();
        long windowStart = now - 1000;
        Deque<Long> q = rateWindows.computeIfAbsent(appKey, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && q.peekFirst() < windowStart) {
                q.pollFirst();
            }
            if (q.size() >= qps) {
                return false;
            }
            q.addLast(now);
            return true;
        }
    }

    /**
     * 写错误响应（不走全局异常处理，拦截器阶段异常需自行写回）。
     *
     * @param response 响应
     * @param e        异常
     * @throws IOException 写失败
     */
    private void writeError(HttpServletResponse response, GisBizException e) throws IOException {
        GisErrorCode code = e.getErrorCode();
        log.warn("开放接口拒绝：{} {} code={}", code.getCode(), e.resolveMessage());
        response.setStatus(code.getHttpStatus());
        response.setContentType("application/json;charset=UTF-8");
        String body = "{\"code\":" + code.getCode()
                + ",\"msg\":\"" + escape(e.resolveMessage()) + "\",\"data\":null}";
        response.getWriter().write(body);
    }

    /**
     * JSON 转义。
     *
     * @param s 原文
     * @return 转义后
     */
    private String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
