package com.ruoyi.emg.collab.ws;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 握手拦截器：把校验结果落到会话属性或拒绝升级。
 *
 * <p>依据：详设 V1.0 §3.3 表 3-3。拒绝时不建立连接，只回 HTTP 状态与业务码头。</p>
 *
 * <h3>为什么自己解析路径与查询参数</h3>
 * Spring 的 URI 模板变量在握手阶段是否已放进 attributes 与具体 HandlerMapping 实现有关，
 * 依赖它会让「房间号取不到」成为环境相关的问题。路径固定为
 * {@code /ws/emg/room/{roomNo}}，直接按前缀切分最稳定；查询参数同理。
 * 解析结果写进 attributes，处理器在 {@code afterConnectionEstablished} 里只读不猜。</p>
 *
 * <h3>为什么拒绝时还要设置 body 之外的东西</h3>
 * 浏览器的 WebSocket API 在握手失败时拿不到响应体，只能看到连接错误。
 * 因此业务码写进 {@code X-Emg-Error-Code} 响应头，前端在 {@code onerror} 里读取
 * （同源代理需要放行该头，部署文档已注明）。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgRoomHandshakeInterceptor implements HandshakeInterceptor {

    private static final Logger log = LoggerFactory.getLogger(EmgRoomHandshakeInterceptor.class);

    /** 端点前缀 */
    private static final String PATH_PREFIX = "/ws/emg/room/";

    private final EmgRoomHandshakeValidator validator;

    /**
     * 构造拦截器。
     *
     * @param validator 握手校验器
     */
    public EmgRoomHandshakeInterceptor(EmgRoomHandshakeValidator validator) {
        this.validator = validator;
    }

    /**
     * 握手前校验。
     *
     * @param request   握手请求
     * @param response  握手响应
     * @param wsHandler 处理器
     * @param attributes 会话属性容器
     * @return 放行返回 true；拒绝返回 false
     */
    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        String path = request.getURI().getPath();
        String roomNo = extractRoomNo(path);
        Map<String, String> query = parseQuery(request.getURI().getRawQuery());
        String token = query.get("token");
        String clientId = query.get("clientId");
        String lastSeq = query.get("lastSeq");

        HttpServletRequest servletRequest = request instanceof ServletServerHttpRequest servlet
                ? servlet.getServletRequest() : null;
        EmgHandshakeResult result = validator.validate(roomNo, token, clientId, lastSeq, servletRequest);
        if (!result.accepted()) {
            HttpStatus status = HttpStatus.resolve(result.httpStatus());
            response.setStatusCode(status == null ? HttpStatus.FORBIDDEN : status);
            if (result.errorCode() != null) {
                response.getHeaders().set(EmgHandshakeResult.ERROR_CODE_HEADER,
                        String.valueOf(result.errorCode().getCode()));
            }
            log.info("WebSocket 握手被拒绝：roomNo={}, status={}, code={}, msg={}",
                    roomNo, result.httpStatus(),
                    result.errorCode() == null ? null : result.errorCode().getCode(), result.message());
            return false;
        }
        attributes.put(EmgWsSessionRegistry.EmgWsAttributes.ROOM_NO, roomNo);
        attributes.put(EmgWsSessionRegistry.EmgWsAttributes.USER_ID, result.identity().userId());
        attributes.put(EmgWsSessionRegistry.EmgWsAttributes.USER_NAME, result.identity().userName());
        attributes.put(EmgWsSessionRegistry.EmgWsAttributes.CLIENT_ID, result.clientId());
        attributes.put(EmgWsSessionRegistry.EmgWsAttributes.LAST_SEQ, result.lastSeq());
        log.debug("WebSocket 握手通过：roomNo={}, userId={}, lastSeq={}",
                roomNo, result.identity().userId(), result.lastSeq());
        return true;
    }

    /**
     * 握手后回调，无需处理。
     *
     * @param request   握手请求
     * @param response  握手响应
     * @param wsHandler 处理器
     * @param exception 握手期异常，可空
     */
    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        if (exception != null) {
            log.warn("WebSocket 握手异常：{}", exception.getMessage());
        }
    }

    /**
     * 从路径中取出房间号。
     *
     * @param path 请求路径
     * @return 房间号；路径不符返回空串
     */
    static String extractRoomNo(String path) {
        if (path == null || !path.startsWith(PATH_PREFIX)) {
            return "";
        }
        String rest = path.substring(PATH_PREFIX.length());
        int slash = rest.indexOf('/');
        return (slash < 0 ? rest : rest.substring(0, slash)).trim();
    }

    /**
     * 解析查询串（不引入额外依赖，手写足够）。
     *
     * @param rawQuery 原始查询串，可空
     * @return 参数表，值为解码后的字符串
     */
    static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> params = new HashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) {
            return params;
        }
        for (String pair : rawQuery.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            String value = eq < 0 ? "" : pair.substring(eq + 1);
            params.put(decode(key), decode(value));
        }
        return params;
    }

    /**
     * URL 解码。
     *
     * @param value 原始值
     * @return 解码结果；编码非法时原样返回
     */
    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8.name());
        } catch (UnsupportedEncodingException | IllegalArgumentException e) {
            return value;
        }
    }
}
