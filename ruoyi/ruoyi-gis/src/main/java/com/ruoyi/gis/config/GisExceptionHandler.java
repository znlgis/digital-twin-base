package com.ruoyi.gis.config;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * GIS 业务异常全局处理器。
 *
 * <p>依据：详细设计 §1.4.4（异常与状态）——所有业务失败统一返回
 * {@code {code, msg, data, traceId}}，业务码与 HTTP 状态码并行（§14.1 错误码全表）。</p>
 *
 * <h3>为什么必须有这个处理器</h3>
 * 没有它时，{@link GisBizException} 会被 RuoYi 默认处理器当作未捕获异常，
 * 统一返回 <b>code=500</b>，导致前端拿不到业务码（如分片缺失应为 2020、
 * MD5 不符应为 2019），无法做精确提示。这在联调中实测发现过。
 *
 * <p>优先级设在 RuoYi 默认处理器之前（{@code Ordered.HIGHEST_PRECEDENCE}），
 * 确保本类先匹配。</p>
 *
 * @author 项目实施组
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GisExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GisExceptionHandler.class);

    /**
     * 处理 GIS 业务异常。
     *
     * @param e 业务异常
     * @return 统一响应（HTTP 状态取错误码定义的状态）
     */
    @ExceptionHandler(GisBizException.class)
    public ResponseEntity<Map<String, Object>> handleGisBizException(GisBizException e) {
        GisErrorCode code = e.getErrorCode();
        log.warn("GIS 业务异常：code={}, msg={}", code.getCode(), e.resolveMessage());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code.getCode());
        body.put("msg", e.resolveMessage());
        body.put("data", null);

        HttpStatus status = HttpStatus.resolve(code.getHttpStatus());
        return ResponseEntity.status(status == null ? HttpStatus.BAD_REQUEST : status).body(body);
    }
}
