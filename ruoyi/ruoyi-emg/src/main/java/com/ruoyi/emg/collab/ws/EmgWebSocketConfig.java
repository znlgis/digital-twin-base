package com.ruoyi.emg.collab.ws;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * WebSocket 端点装配。
 *
 * <p>依据：详设 V1.0 §3.1 表 3-1——{@code emg.ws.enabled} 控制 WebSocket 与 SSE 端点，
 * 关闭时「仅保留 REST，前端轮询」。本类据此加 {@code @ConditionalOnProperty}：关闭时
 * 端点与处理器都不注册，但补拉接口仍在，前端可以退化为轮询。</p>
 *
 * <h3>为什么路径含 URI 模板变量</h3>
 * 端点是 {@code /ws/emg/room/{roomNo}}（表 3-3）。这里按模板注册，实际房间号由拦截器
 * 从请求路径解析后写入会话属性——见 {@link EmgRoomHandshakeInterceptor} 的说明。</p>
 *
 * <h3>为什么不在 URL 里做鉴权</h3>
 * 浏览器 WebSocket 不能设置请求头，令牌只能走查询参数；Spring Security 的过滤器链
 * 对升级请求不生效，因此鉴权必须放在握手拦截器里（§3.3「握手阶段携带令牌」）。</p>
 *
 * <h3>跨域策略</h3>
 * 默认不放开跨域（同源部署）。若前端与后端不同源，由部署层用反向代理统一域名，
 * 或显式配置 {@code emg.ws.allowed-origins} 白名单。刻意不写死 {@code "*"}：
 * 打开通配后任意站点都能携带用户令牌建立连接，等于把实时通道暴露给第三方页面。</p>
 *
 * @author 项目实施组
 */
@Configuration
@EnableWebSocket
@ConditionalOnProperty(name = "emg.ws.enabled", havingValue = "true", matchIfMissing = true)
public class EmgWebSocketConfig implements WebSocketConfigurer {

    /** 端点路径 */
    public static final String ENDPOINT_PATH = "/ws/emg/room/{roomNo}";

    private final EmgRoomWebSocketHandler handler;
    private final EmgRoomHandshakeInterceptor handshakeInterceptor;
    private final String[] allowedOrigins;

    /**
     * 构造配置。
     *
     * @param handler             处理器
     * @param handshakeInterceptor 握手拦截器
     * @param allowedOrigins      允许的来源，逗号分隔；空表示同源
     */
    public EmgWebSocketConfig(EmgRoomWebSocketHandler handler,
                              EmgRoomHandshakeInterceptor handshakeInterceptor,
                              @Value("${emg.ws.allowed-origins:}") String allowedOrigins) {
        this.handler = handler;
        this.handshakeInterceptor = handshakeInterceptor;
        this.allowedOrigins = allowedOrigins == null || allowedOrigins.isBlank()
                ? new String[0]
                : java.util.Arrays.stream(allowedOrigins.split(","))
                        .map(String::trim)
                        .filter(origin -> !origin.isEmpty())
                        .toArray(String[]::new);
    }

    /**
     * 注册端点。
     *
     * @param registry 注册表
     */
    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        var registration = registry.addHandler(handler, ENDPOINT_PATH)
                .addInterceptors(handshakeInterceptor);
        if (allowedOrigins.length > 0) {
            registration.setAllowedOriginPatterns(allowedOrigins);
        } else {
            // 不调用 setAllowedOriginPatterns：Spring 默认拒绝跨域，即同源部署
            registration.setAllowedOrigins(allowedOrigins);
        }
    }
}
