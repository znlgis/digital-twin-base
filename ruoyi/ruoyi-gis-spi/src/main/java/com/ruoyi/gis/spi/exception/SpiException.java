package com.ruoyi.gis.spi.exception;

/**
 * SPI 契约唯一允许抛出的业务异常。
 *
 * <p>依据：V1.2 §6.15.1——SPI 只抛本异常与 {@link IllegalArgumentException}，不抛受检异常、不吞异常。</p>
 *
 * <p>本类刻意不复用平台内部的 {@code com.ruoyi.gis.common.GisBizException}：
 * 契约层若依赖实现层的异常类，业务模块就会被平台实现绑架，违背 V1.3 §2.7.3 的“零实现依赖”。</p>
 *
 * @author 项目实施组
 */
public class SpiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** 契约错误码 */
    private final SpiErrorCode errorCode;

    public SpiException(SpiErrorCode errorCode, String message) {
        super(message == null || message.isEmpty() ? errorCode.getMessage() : message);
        this.errorCode = errorCode;
    }

    public SpiException(SpiErrorCode errorCode) {
        this(errorCode, null);
    }

    public SpiException(SpiErrorCode errorCode, String message, Throwable cause) {
        super(message == null || message.isEmpty() ? errorCode.getMessage() : message, cause);
        this.errorCode = errorCode;
    }

    public SpiErrorCode getErrorCode() {
        return errorCode;
    }

    public int getCode() {
        return errorCode.getCode();
    }
}
