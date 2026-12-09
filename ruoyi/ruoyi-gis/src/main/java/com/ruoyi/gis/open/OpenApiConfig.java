package com.ruoyi.gis.open;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 开放接口配置（WBS-P403）。
 *
 * <p>注册 {@link OpenApiInterceptor} 到 {@code /api/open/v1/**}。</p>
 *
 * <p>请求体由 RuoYi 自带的 RepeatableFilter 包装成 RepeatedlyRequestWrapper
 * （可重复读），拦截器从中取原始 body 计算签名。不再需要自建包装器——
 * 之前自建版本因过滤器顺序问题拿不到 body，导致带 body 的请求全部验签失败。</p>
 *
 * @author 项目实施组
 */
@Configuration
public class OpenApiConfig implements WebMvcConfigurer {

    private final OpenApiInterceptor interceptor;

    public OpenApiConfig(OpenApiInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor)
                .addPathPatterns("/api/open/v1/**")
                // 错误页与健康检查不需要签名
                .excludePathPatterns("/api/open/v1/health");
    }
}
