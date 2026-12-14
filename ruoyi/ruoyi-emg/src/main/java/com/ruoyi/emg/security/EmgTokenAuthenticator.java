package com.ruoyi.emg.security;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 令牌认证端口：把访问令牌解析成登录身份。
 *
 * <p>为什么要抽接口：WebSocket 握手不经过 Spring Security 过滤器链（升级请求在
 * 容器层被接管），平台 {@code TokenService} 也从缓存里取 {@code LoginUser}。
 * 业务侧只需要「令牌 → 身份」这一步，抽成接口后握手校验器可以单测，
 * 独立部署时换成调用统一身份认证的实现即可。</p>
 *
 * <p><b>为什么还需要 HttpServletRequest</b>：平台 {@code TokenService.getLoginUser}
 * 从请求头取令牌，而浏览器 {@code new WebSocket()} 不能自定义请求头，
 * 令牌只能走查询参数。解析实现会用包装器把查询参数「伪装」成请求头，
 * 因此需要原始请求对象。</p>
 *
 * @author 项目实施组
 */
public interface EmgTokenAuthenticator {

    /**
     * 解析令牌。
     *
     * @param token   访问令牌（不含 Bearer 前缀）
     * @param request 原始 HTTP 请求，可为空
     * @return 登录身份；令牌无效、过期或认证服务不可用时返回 null，不抛异常
     */
    EmgLoginIdentity authenticate(String token, HttpServletRequest request);
}
