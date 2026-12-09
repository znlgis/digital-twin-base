package com.ruoyi.gis.common;

/**
 * GIS 业务异常。
 *
 * <p>所有可预期的业务失败统一抛本异常，由全局异常处理器转换为统一响应体与 HTTP 状态码。
 * 禁止在业务代码中直接返回错误码或拼装错误响应。</p>
 *
 * @author 项目实施组
 */
public class GisBizException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** 业务错误码 */
    private final GisErrorCode errorCode;

    /** 错误码占位参数的填充值，用于替换提示语中的 %s */
    private final transient Object[] args;

    public GisBizException(GisErrorCode errorCode) {
        this(errorCode, (Object[]) null);
    }

    public GisBizException(GisErrorCode errorCode, Object... args) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
        this.args = args;
    }

    public GisBizException(GisErrorCode errorCode, Throwable cause, Object... args) {
        super(errorCode.getMessage(), cause);
        this.errorCode = errorCode;
        this.args = args;
    }

    public GisErrorCode getErrorCode() {
        return errorCode;
    }

    public Object[] getArgs() {
        return args == null ? new Object[0] : args.clone();
    }

    /**
     * 生成带占位参数的提示语；无参数时返回错误码默认文案。
     *
     * @return 可直接返回给前端的提示语
     */
    public String resolveMessage() {
        if (args == null || args.length == 0) {
            return errorCode.getMessage();
        }
        return String.format(errorCode.getMessage(), args);
    }
}
