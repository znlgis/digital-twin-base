package com.ruoyi.emg.controller;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.UUID;

/**
 * 业务异常全局处理器。
 *
 * <p>依据：详设 V1.0 §3.8 与 §6.1 通用约定——失败体固定为 {@code code、msg、traceId} 三字段，
 * 不含 data；业务码放响应体，HTTP 状态按业务方案 §14.1 末段收敛（见
 * {@link EmgErrorCode#resolveHttpStatus(int)}）。</p>
 *
 * <h3>为什么必须有这个处理器</h3>
 * RuoYi 默认的 {@code GlobalExceptionHandler} 把所有 RuntimeException 都转成
 * {@code AjaxResult.error(msg)}，响应体里的 code 是平台码（500），业务码 6xxx 全部丢失；
 * 前端拦截器要按业务码切换只读态、弹口令错误提示，拿到 500 就什么都做不了。
 * 此外 RuoYi 的处理器总是返回 HTTP 200，而本系统的接口表要求 401/403/404/409 等状态
 * 在网关日志里可分层，两者口径不一致会让排障时先怀疑网关。
 *
 * <p>优先级设为 {@code Ordered.HIGHEST_PRECEDENCE}，确保先于平台默认处理器匹配；
 * 不修改平台处理器本身（业务不得反向依赖平台实现）。</p>
 *
 * <h3>为什么响应体用平台的 {@link AjaxResult}</h3>
 * 详设 §6.1 的失败体是 {@code {code, msg, traceId}}，与 RuoYi 的 {@link AjaxResult}
 * （code/msg/data）只差 data。用 AjaxResult 承载并只填 code/msg（再追加 traceId），
 * 前端拦截器、网关日志与其它模块的解析逻辑保持一致；若自定义一个结构，
 * 前端就得为业务接口单独写一套解析。这里刻意不写 data：失败体按约定不含 data。</p>
 *
 * <h3>6013 为什么带 data</h3>
 * 详设 §6.1 表 6-1 规定失败体只有 code/msg/traceId，而 §8.4 表 8-4 又要求版本冲突
 * 「返回 6013 附带最新内容」让前端直接渲染服务端版本。两处并不矛盾：§6.1 是通用失败体，
 * 6013 是唯一需要携带业务数据的失败语义。实现上只有 {@link EmgBizException#getData()}
 * 非空时才追加 data，其余失败码的响应结构与 §6.1 逐字一致。</p>
 *
 * <h3>为什么参数异常也在这里接</h3>
 * {@code @Valid} 失败、JSON 解析失败、路径变量类型不匹配同样是「业务码 + 固定响应体」的场景。
 * 交给平台默认处理器会得到 code=500 的响应，前端无法区分「填错了」与「服务炸了」。</p>
 *
 * @author 项目实施组
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class EmgExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(EmgExceptionHandler.class);

    /** 链路追踪请求头，与详设 §6.1 表 6-1 一致 */
    private static final String TRACE_HEADER = "X-Trace-Id";

    /**
     * 处理业务异常。
     *
     * @param e       业务异常
     * @param request 当前请求，用于回填 traceId
     * @return 统一失败体与业务码对应的 HTTP 状态
     */
    @ExceptionHandler(EmgBizException.class)
    public ResponseEntity<AjaxResult> handleBizException(EmgBizException e, HttpServletRequest request) {
        EmgErrorCode code = e.getErrorCode();
        String traceId = resolveTraceId(request, e.getTraceId());
        log.warn("业务异常：code={}({}), msg={}, traceId={}",
                code.getCode(), code.getMeaning(), e.resolveMessage(), traceId);
        AjaxResult body = failureBody(code.getCode(), e.resolveMessage(), traceId);
        if (e.getData() != null && !e.getData().isEmpty()) {
            // 仅 6013 会带：前端据此直接展示服务端最新版本，不再发第二次查询
            body.put("data", e.getData());
        }
        return ResponseEntity.status(resolveHttpStatus(code)).body(body);
    }

    /**
     * 处理 Bean Validation 校验失败（{@code @RequestBody @Valid}）。
     *
     * @param e       校验异常
     * @param request 当前请求
     * @return 6101 失败体（HTTP 200，6101 不在 §14.1 末段的非 200 白名单内）
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<AjaxResult> handleMethodArgumentNotValid(MethodArgumentNotValidException e,
                                                                  HttpServletRequest request) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String detail = fieldError == null
                ? EmgErrorCode.TRANSPORT_PARAM_INVALID.getSuggestion()
                : fieldError.getField() + "：" + fieldError.getDefaultMessage();
        return transportFailure(EmgErrorCode.TRANSPORT_PARAM_INVALID, detail, request);
    }

    /**
     * 处理表单/查询参数绑定校验失败。
     *
     * @param e       绑定异常
     * @param request 当前请求
     * @return 6101 失败体
     */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<AjaxResult> handleBindException(BindException e, HttpServletRequest request) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String detail = fieldError == null
                ? EmgErrorCode.TRANSPORT_PARAM_INVALID.getSuggestion()
                : fieldError.getField() + "：" + fieldError.getDefaultMessage();
        return transportFailure(EmgErrorCode.TRANSPORT_PARAM_INVALID, detail, request);
    }

    /**
     * 处理请求体无法解析。
     *
     * @param e       解析异常
     * @param request 当前请求
     * @return 6102 失败体
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<AjaxResult> handleBodyUnreadable(HttpMessageNotReadableException e,
                                                          HttpServletRequest request) {
        log.debug("请求体解析失败：{}", e.getMessage());
        return transportFailure(EmgErrorCode.TRANSPORT_BODY_INVALID,
                EmgErrorCode.TRANSPORT_BODY_INVALID.getSuggestion(), request);
    }

    /**
     * 处理必填查询参数缺失。
     *
     * @param e       缺参异常
     * @param request 当前请求
     * @return 6101 失败体
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<AjaxResult> handleMissingParameter(MissingServletRequestParameterException e,
                                                            HttpServletRequest request) {
        return transportFailure(EmgErrorCode.TRANSPORT_PARAM_INVALID,
                "缺少必要参数：" + e.getParameterName(), request);
    }

    /**
     * 处理路径变量或查询参数类型不匹配。
     *
     * @param e       类型不匹配异常
     * @param request 当前请求
     * @return 6101 失败体
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<AjaxResult> handleTypeMismatch(MethodArgumentTypeMismatchException e,
                                                        HttpServletRequest request) {
        return transportFailure(EmgErrorCode.TRANSPORT_PARAM_INVALID,
                "参数 " + e.getName() + " 类型不正确", request);
    }

    /**
     * 处理参数非法（服务层对 SPI DTO 等场景使用的 {@link IllegalArgumentException}）。
     *
     * @param e       参数异常
     * @param request 当前请求
     * @return 6101 失败体
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<AjaxResult> handleIllegalArgument(IllegalArgumentException e,
                                                           HttpServletRequest request) {
        String detail = e.getMessage() == null || e.getMessage().isBlank()
                ? EmgErrorCode.TRANSPORT_PARAM_INVALID.getSuggestion()
                : e.getMessage();
        return transportFailure(EmgErrorCode.TRANSPORT_PARAM_INVALID, detail, request);
    }

    /**
     * 组装通用传输段失败体。
     *
     * @param code    错误码
     * @param detail  文案
     * @param request 当前请求
     * @return 响应
     */
    private ResponseEntity<AjaxResult> transportFailure(EmgErrorCode code, String detail,
                                                        HttpServletRequest request) {
        String traceId = resolveTraceId(request, null);
        log.warn("请求参数异常：code={}({}), msg={}, traceId={}",
                code.getCode(), code.getMeaning(), detail, traceId);
        return ResponseEntity.status(resolveHttpStatus(code))
                .body(failureBody(code.getCode(), detail, traceId));
    }

    /**
     * 按枚举中的 HTTP 状态构造 {@link HttpStatus}。
     *
     * @param code 错误码
     * @return 解析成功返回对应状态，未识别（理论不可达）退回 200
     */
    private HttpStatus resolveHttpStatus(EmgErrorCode code) {
        HttpStatus status = HttpStatus.resolve(code.getHttpStatus());
        return status == null ? HttpStatus.OK : status;
    }

    /**
     * 组装失败体：只含 code、msg、traceId，不含 data（详设 §6.1 表 6-1）。
     *
     * @param code    业务码
     * @param msg     文案
     * @param traceId 链路标识
     * @return 平台统一响应对象（业务码 + 文案 + 链路标识）
     */
    private AjaxResult failureBody(int code, String msg, String traceId) {
        return AjaxResult.error(code, msg).put("traceId", traceId);
    }

    /**
     * 解析链路标识：优先用异常上绑定的，其次请求头，最后生成。
     *
     * @param request  当前请求，可为空（异步线程）
     * @param fromError 异常上绑定的 traceId，可为空
     * @return 非空 traceId
     */
    private String resolveTraceId(HttpServletRequest request, String fromError) {
        if (fromError != null && !fromError.isBlank()) {
            return fromError;
        }
        if (request != null) {
            String header = request.getHeader(TRACE_HEADER);
            if (header != null && !header.isBlank()) {
                return header;
            }
        }
        return UUID.randomUUID().toString().replace("-", "");
    }
}