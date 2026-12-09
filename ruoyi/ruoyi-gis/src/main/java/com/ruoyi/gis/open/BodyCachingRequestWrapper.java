package com.ruoyi.gis.open;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 请求体缓存包装器（开放接口签名需要读取 body）。
 *
 * <p>Servlet 的 {@code getInputStream()} 只能读一次。签名校验读完 body 后，
 * 后续的 {@code @RequestBody} 反序列化就拿不到数据了。
 * 因此用包装器把 body 缓存成字节数组，允许多次读取。</p>
 *
 * @author 项目实施组
 */
public class BodyCachingRequestWrapper extends HttpServletRequestWrapper {

    /** 缓存的请求体 */
    private final byte[] cachedBody;

    public BodyCachingRequestWrapper(HttpServletRequest request) throws java.io.IOException {
        super(request);
        this.cachedBody = request.getInputStream().readAllBytes();
    }

    /**
     * 取缓存的请求体字符串。
     *
     * @return 请求体
     */
    public String getCachedBody() {
        return new String(cachedBody, StandardCharsets.UTF_8);
    }

    @Override
    public ServletInputStream getInputStream() {
        ByteArrayInputStream in = new ByteArrayInputStream(cachedBody);
        return new ServletInputStream() {
            @Override
            public boolean isFinished() {
                return in.available() == 0;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener listener) {
                // 同步读取，无需实现
            }

            @Override
            public int read() {
                return in.read();
            }
        };
    }

    @Override
    public BufferedReader getReader() {
        return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
    }
}
