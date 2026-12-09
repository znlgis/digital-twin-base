package com.ruoyi.gis.common;

/**
 * GIS 业务异常。
 *
 * <p>所有可预期的业务失败统一抛本异常，由全局异常处理器转换为统一响应体与 HTTP 状态码。
 * 禁止在业务代码中直接返回错误码或拼装错误响应。</p>
 *
 * <h3>构造器重载说明（重要）</h3>
 * 本类<b>不提供 {@code (GisErrorCode, Object... args)}</b> 形式的可变参数构造器。
 * 原因是：{@code new GisBizException(code, "细节", cause)} 会被 Java 解析为
 * {@code (GisErrorCode, Object... args)} 而非 {@code (GisErrorCode, String, Throwable)}，
 * 导致 <b>cause 丢失、细节被当作格式化参数</b>，最终数据库里只剩枚举默认文案——P1 阶段
 * 曾因此排查不到建表失败的真正 SQL 错误。
 *
 * <p>因此提供三个语义明确的构造器：</p>
 * <ul>
 *   <li>{@code (code)} —— 只用错误码默认文案；</li>
 *   <li>{@code (code, detail)} —— 携带具体细节，{@link #resolveMessage()} 优先返回细节；</li>
 *   <li>{@code (code, detail, cause)} —— 同时保留原始异常栈。</li>
 * </ul>
 *
 * @author 项目实施组
 */
public class GisBizException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** 业务错误码 */
    private final GisErrorCode errorCode;

    /** 具体细节，可为空 */
    private final String detail;

    public GisBizException(GisErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
        this.detail = null;
    }

    public GisBizException(GisErrorCode errorCode, String detail) {
        super(detail == null || detail.isBlank() ? errorCode.getMessage() : detail);
        this.errorCode = errorCode;
        this.detail = detail;
    }

    public GisBizException(GisErrorCode errorCode, String detail, Throwable cause) {
        super(detail == null || detail.isBlank() ? errorCode.getMessage() : detail, cause);
        this.errorCode = errorCode;
        this.detail = detail;
    }

    public GisErrorCode getErrorCode() {
        return errorCode;
    }

    public String getDetail() {
        return detail;
    }

    /**
     * 生成给前端的提示语：优先返回具体细节，缺省用错误码默认文案。
     *
     * @return 提示语
     */
    public String resolveMessage() {
        return detail == null || detail.isBlank() ? errorCode.getMessage() : detail;
    }
}
