package com.ruoyi.gis.spi.impl;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.spi.exception.SpiErrorCode;
import com.ruoyi.gis.spi.exception.SpiException;

/**
 * 平台内部错误码 → 契约错误码的映射。
 *
 * <p>依据：V1.2 §6.15.3 表 6-11。映射表只覆盖业务侧需要分支处理的错误，
 * 未登记的内部错误一律归 {@link SpiErrorCode#INTERNAL_ERROR}，避免业务按平台内部编号做逻辑。</p>
 *
 * @author 项目实施组
 */
final class SpiExceptionMapper {

    private SpiExceptionMapper() {
    }

    /**
     * 把内部业务码映射为契约错误码。
     *
     * @param code 内部错误码
     * @return 契约错误码，未登记返回 INTERNAL_ERROR
     */
    static SpiErrorCode map(GisErrorCode code) {
        if (code == null) {
            return SpiErrorCode.INTERNAL_ERROR;
        }
        switch (code) {
            case SPATIAL_PARSE_FAILED:
            case CRS_MISMATCH:
                return SpiErrorCode.SPATIAL_PARSE_FAILED;
            case CRS_RECOGNIZE_FAILED:
                return SpiErrorCode.CRS_UNRECOGNIZED;
            case LAYER_DUPLICATE:
                return SpiErrorCode.LAYER_CODE_DUPLICATED;
            case LAYER_NOT_FOUND:
                return SpiErrorCode.LAYER_NOT_FOUND;
            case GEOMETRY_EMPTY_OR_OUT_OF_BOUNDS:
            case GEOMETRY_FORMAT_INVALID:
            case GEOMETRY_VALIDATE_FAILED:
                return SpiErrorCode.GEOMETRY_INVALID;
            case LAYER_READ_DENIED:
            case LAYER_EDIT_DENIED:
            case RESOURCE_FORBIDDEN:
                return SpiErrorCode.PERMISSION_DENIED;
            default:
                return SpiErrorCode.INTERNAL_ERROR;
        }
    }

    /**
     * 执行平台调用并统一转换为契约异常。
     *
     * @param action 平台调用
     * @param <T>    返回类型
     * @return 平台返回值
     * @throws SpiException 平台业务异常（已映射）
     */
    static <T> T call(java.util.function.Supplier<T> action) {
        try {
            return action.get();
        } catch (GisBizException e) {
            throw new SpiException(map(e.getErrorCode()), e.resolveMessage());
        } catch (IllegalArgumentException e) {
            throw e;
        }
    }
}
