package com.ruoyi.gis.spi.exception;

/**
 * SPI 错误码：契约层与业务侧的唯一稳定编码。
 *
 * <p>依据：详细设计说明书 V1.2 §6.15.3 表 6-11。这里只登记<b>必须由业务侧分支处理</b>的错误，
 * 不复制平台内部 1xxx—5xxx 全量枚举——契约层不认识平台实现，也就不能向业务泄漏平台内部编号。</p>
 *
 * <p>平台实现抛 {@code SpiException} 时把内部 {@code GisErrorCode} 映射到本枚举；
 * 未映射的内部异常一律归为 {@link #INTERNAL_ERROR}。业务侧按本枚举做降级，不解析消息文本。</p>
 *
 * @author 项目实施组
 */
public enum SpiErrorCode {

    /** 空间数据解析失败（平台 2001）：业务提示检查图形 */
    SPATIAL_PARSE_FAILED(2001, "空间数据解析失败"),

    /** 坐标系无法识别（平台 2002）：业务要求显式指定 srid 后重试 */
    CRS_UNRECOGNIZED(2002, "坐标系无法识别"),

    /** 图层编码已存在（平台 2006）：业务重新生成编码后重试一次 */
    LAYER_CODE_DUPLICATED(2006, "图层编码已存在"),

    /** 图层不存在或已停用（平台 2007）：业务标记图层失效 */
    LAYER_NOT_FOUND(2007, "图层不存在或已停用"),

    /** 几何为空或越界（平台 2010）：业务剔除该要素并记录清单 */
    GEOMETRY_INVALID(2010, "几何为空或坐标越界"),

    /** 无图层读取权限（平台 3002）：业务拒绝发布 */
    PERMISSION_DENIED(3002, "无图层读取权限"),

    /** 数据库异常（平台 5001）：业务回滚并提示稍后重试 */
    DATABASE_ERROR(5001, "数据库异常"),

    /** 未映射的内部异常：业务按“平台暂不可用”处理 */
    INTERNAL_ERROR(5999, "平台内部异常");

    private final int code;
    private final String message;

    SpiErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }
}
