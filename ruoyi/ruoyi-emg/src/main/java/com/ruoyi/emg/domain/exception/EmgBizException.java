package com.ruoyi.emg.domain.exception;

import java.util.Map;

/**
 * 业务异常：业务模块内唯一允许抛出的受控异常。
 *
 * <p>依据：详设 V1.0 §3.8「异常处理与错误码实现」——业务失败必须携带 6xxx 业务码，
 * 由全局处理器统一转成 {@code {code, msg, traceId}} 响应体，禁止在控制层各写一套。</p>
 *
 * <h3>为什么继承 RuntimeException</h3>
 * 业务规则校验散落在 service 的多个分支里，若用受检异常，每个方法签名都要声明 throws，
 * 一层层透传到 controller 后仍然要转成响应，收益为零。运行期异常由
 * {@code EmgExceptionHandler} 兜住，不会泄漏成 500。</p>
 *
 * <h3>detail 与 suggestion 的分工</h3>
 * 枚举里的「建议提示」是可直接展示的兜底文案；{@code detail} 只在能提供更具体信息时使用
 * （例如「图形 3f2a… 已被 10086 锁定」），最终展示文案由 {@link #resolveMessage()} 统一决定。
 * 这样日志里能拿到精确上下文，前端又不需要自己拼句子。</p>
 *
 * <p><b>traceId 为什么在异常里</b>：补拉与实时通道的失败发生在异步线程与握手阶段，
 * 那时 MDC 可能已被清空；把进入业务时的 traceId 绑在异常上，响应体才能与链路日志对上。</p>
 *
 * @author 项目实施组
 */
public class EmgBizException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** 业务错误码，非空 */
    private final EmgErrorCode errorCode;

    /** 补充上下文，可为空；为空时展示建议提示 */
    private final String detail;

    /** 链路标识，可为空 */
    private final String traceId;

    /**
     * 失败响应附带的业务数据，可为空。
     *
     * <p>不是「所有失败都带 data」——详设 §6.1 表 6-1 规定失败体只有 code/msg/traceId。
     * 这个字段只为 §8.4 表 8-4 「版本冲突返回 6013 附带最新内容」而存在：前端收到 6013 后
     * 必须能直接把服务端版本渲染出来让用户比对，若再发一次查询，会与「冲突」语义之间
     * 产生一次新的竞态。除 6013 外的失败一律保持 data 为空，响应结构与 §6.1 完全一致。</p>
     */
    private final Map<String, Object> data;

    /**
     * 仅带错误码构造：展示建议提示。
     *
     * @param errorCode 业务错误码
     */
    public EmgBizException(EmgErrorCode errorCode) {
        this(errorCode, null, null, null, null);
    }

    /**
     * 带补充上下文构造。
     *
     * @param errorCode 业务错误码
     * @param detail    具体上下文，可为空
     */
    public EmgBizException(EmgErrorCode errorCode, String detail) {
        this(errorCode, detail, null, null, null);
    }

    /**
     * 带补充上下文与原因构造，用于包装底层异常（如 SPI 超时）。
     *
     * @param errorCode 业务错误码
     * @param detail    具体上下文，可为空
     * @param cause     原始异常，可为空
     */
    public EmgBizException(EmgErrorCode errorCode, String detail, Throwable cause) {
        this(errorCode, detail, null, cause, null);
    }

    /**
     * 带业务数据的构造（6013 版本冲突专用）。
     *
     * @param errorCode 业务错误码
     * @param detail    具体上下文，可为空
     * @param data      失败响应要附带的数据，可为空；仅 6013 建议使用
     */
    public EmgBizException(EmgErrorCode errorCode, String detail, Map<String, Object> data) {
        this(errorCode, detail, null, null, data);
    }

    /**
     * 全参构造。
     *
     * @param errorCode 业务错误码，为 null 时按 6032 处理（防止 NPE 吞掉原始失败）
     * @param detail    具体上下文，可为空
     * @param traceId   链路标识，可为空
     * @param cause     原始异常，可为空
     */
    public EmgBizException(EmgErrorCode errorCode, String detail, String traceId, Throwable cause) {
        this(errorCode, detail, traceId, cause, null);
    }

    /**
     * 全参构造（含业务数据）。
     *
     * @param errorCode 业务错误码，为 null 时按 6032 处理
     * @param detail    具体上下文，可为空
     * @param traceId   链路标识，可为空
     * @param cause     原始异常，可为空
     * @param data      失败响应附带的数据，可为空
     */
    public EmgBizException(EmgErrorCode errorCode, String detail, String traceId, Throwable cause,
                           Map<String, Object> data) {
        super(detail, cause);
        this.errorCode = errorCode == null ? EmgErrorCode.PLATFORM_UNAVAILABLE : errorCode;
        this.detail = detail;
        this.traceId = traceId;
        this.data = data;
    }

    /**
     * 业务错误码。
     *
     * @return 非空的错误码
     */
    public EmgErrorCode getErrorCode() {
        return errorCode;
    }

    /**
     * 业务码数值。
     *
     * @return 6xxx
     */
    public int getCode() {
        return errorCode.getCode();
    }

    /**
     * 补充上下文。
     *
     * @return 可能为空的上下文
     */
    public String getDetail() {
        return detail;
    }

    /**
     * 链路标识。
     *
     * @return 可能为空的 traceId
     */
    public String getTraceId() {
        return traceId;
    }

    /**
     * 失败响应附带的业务数据。
     *
     * @return 可能为空的只读数据
     */
    public Map<String, Object> getData() {
        return data;
    }

    /**
     * 解析最终展示文案。
     *
     * <p>detail 是运行时上下文，可能包含技术细节，只作为首选；
     * 没有 detail 时退回枚举的建议提示，保证任何分支都有可直接展示的中文。</p>
     *
     * @return 非空文案
     */
    public String resolveMessage() {
        if (detail != null && !detail.isBlank()) {
            return detail;
        }
        return errorCode.getSuggestion();
    }

    /**
     * 附加 traceId 的副本。
     *
     * <p>异常在跨线程（SPI 线程池、广播线程）时 MDC 会丢失，调用方用本方法补上链路标识，
     * 保持原始堆栈与错误码不变。</p>
     *
     * @param traceIdValue 链路标识，可为空
     * @return 新的异常实例；traceIdValue 为空时返回自身
     */
    public EmgBizException withTraceId(String traceIdValue) {
        if (traceIdValue == null || traceIdValue.isBlank()) {
            return this;
        }
        EmgBizException copy = new EmgBizException(errorCode, detail, traceIdValue, getCause(), data);
        copy.setStackTrace(this.getStackTrace());
        return copy;
    }
}