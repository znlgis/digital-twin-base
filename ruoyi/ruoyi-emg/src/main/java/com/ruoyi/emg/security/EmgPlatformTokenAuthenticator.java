package com.ruoyi.emg.security;

import com.ruoyi.common.core.domain.model.LoginUser;
import com.ruoyi.framework.web.service.TokenService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 基于平台 {@link TokenService} 的令牌认证实现。
 *
 * <p>依据：详设 V1.0 §3.3 表 3-3——握手参数为 {@code token}（平台签发的访问令牌）。</p>
 *
 * <h3>为什么用请求包装器而不是自己解析 JWT</h3>
 * 平台令牌的「有效性」不只在 JWT 签名里：{@code TokenService.getLoginUser} 还会去
 * Redis 查 {@code login_tokens:{uuid}}，这一步同时覆盖了「用户被强制下线」「令牌被刷新」
 * 两种场景。自己解析 JWT 只能验签，无法感知强制下线——那正是安全上最需要拦住的场景。
 * 用包装器把查询参数伪装成平台约定的请求头，就能完整复用平台的判定逻辑，
 * 也避免在业务模块里复制一份 JWT 密钥配置。</p>
 *
 * <p><b>为什么返回 null 而不是抛异常</b>：认证失败是握手阶段的正常分支，
 * 由校验器统一翻译成 401 + 6101；抛异常会让「令牌过期」与「认证服务故障」这两类
 * 完全不同的原因在图上层混成一个 500。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgPlatformTokenAuthenticator implements EmgTokenAuthenticator {

    private static final Logger log = LoggerFactory.getLogger(EmgPlatformTokenAuthenticator.class);

    /** 平台令牌前缀 */
    private static final String BEARER_PREFIX = "Bearer ";

    private final ObjectProvider<TokenService> tokenServiceProvider;
    private final String tokenHeader;

    /**
     * 构造认证实现。
     *
     * @param tokenServiceProvider 平台令牌服务，可缺失（独立部署时为 null）
     * @param tokenHeader          令牌请求头名，取平台配置 {@code token.header}，缺省 Authorization
     */
    @Autowired
    public EmgPlatformTokenAuthenticator(ObjectProvider<TokenService> tokenServiceProvider,
                                         @Value("${token.header:Authorization}") String tokenHeader) {
        this.tokenServiceProvider = tokenServiceProvider;
        this.tokenHeader = tokenHeader;
    }

    /**
     * 解析令牌。
     *
     * @param token   访问令牌
     * @param request 原始请求
     * @return 登录身份；无法解析返回 null
     */
    @Override
    public EmgLoginIdentity authenticate(String token, HttpServletRequest request) {
        if (token == null || token.isBlank() || request == null) {
            return null;
        }
        TokenService tokenService = tokenServiceProvider.getIfAvailable();
        if (tokenService == null) {
            log.debug("平台令牌服务未装配，握手鉴权不可用");
            return null;
        }
        HttpServletRequest wrapped = new TokenHeaderRequestWrapper(request, tokenHeader, BEARER_PREFIX + token);
        try {
            LoginUser loginUser = tokenService.getLoginUser(wrapped);
            if (loginUser == null || loginUser.getUser() == null || loginUser.getUserId() == null) {
                return null;
            }
            String userName = loginUser.getUser().getNickName() == null
                    || loginUser.getUser().getNickName().isBlank()
                    ? loginUser.getUsername() : loginUser.getUser().getNickName();
            return new EmgLoginIdentity(loginUser.getUserId(), userName, loginUser.getDeptId());
        } catch (RuntimeException e) {
            log.warn("握手令牌解析失败：{}", e.getMessage());
            return null;
        }
    }

    /**
     * 把查询参数里的令牌伪装成平台约定的请求头。
     *
     * <p>只覆盖 {@code getHeader}，其它行为全部委托原始请求；这样平台侧任何
     * 头部相关逻辑（如令牌续期）都保持可用。</p>
     */
    private static final class TokenHeaderRequestWrapper extends HttpServletRequestWrapper {

        private final String headerName;
        private final String headerValue;

        private TokenHeaderRequestWrapper(HttpServletRequest request, String headerName, String headerValue) {
            super(request);
            this.headerName = headerName;
            this.headerValue = headerValue;
        }

        @Override
        public String getHeader(String name) {
            if (headerName != null && headerName.equalsIgnoreCase(name)) {
                return headerValue;
            }
            return super.getHeader(name);
        }
    }
}
