package com.ruoyi.gis.spatial;

import com.ruoyi.gis.common.GisErrorCode;

/**
 * 空间管道异常。
 *
 * <p>适配层内所有受检与非受检异常统一转换成本异常，携带业务错误码与原始原因，
 * 接口层可按错误码返回 2001、2002、2004 等。</p>
 *
 * @author 项目实施组
 */
public class SpatialException extends Exception {

    private static final long serialVersionUID = 1L;

    /** 业务错误码 */
    private final GisErrorCode errorCode;

    public SpatialException(GisErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }

    public SpatialException(GisErrorCode errorCode, String detail) {
        super(detail == null || detail.isEmpty() ? errorCode.getMessage() : detail);
        this.errorCode = errorCode;
    }

    public SpatialException(GisErrorCode errorCode, Throwable cause) {
        super(errorCode.getMessage(), cause);
        this.errorCode = errorCode;
    }

    public SpatialException(GisErrorCode errorCode, String detail, Throwable cause) {
        super(detail == null || detail.isEmpty() ? errorCode.getMessage() : detail, cause);
        this.errorCode = errorCode;
    }

    public GisErrorCode getErrorCode() {
        return errorCode;
    }
}
