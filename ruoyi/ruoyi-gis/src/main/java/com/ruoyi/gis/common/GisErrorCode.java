package com.ruoyi.gis.common;

/**
 * GIS 业务错误码。
 *
 * <p>分段规则：1xxx 参数与请求、2xxx 空间数据与任务、3xxx 权限与配额、
 * 4xxx 预留（外部依赖与第三方平台）、5xxx 服务异常。
 * 业务码与 HTTP 状态码并行，前端按业务码映射中文文案。</p>
 *
 * <p>新增错误码必须先在设计说明书 14.1 节登记，再在此处添加，禁止就地发明。</p>
 *
 * @author 项目实施组
 */
public enum GisErrorCode {

    /* ---------------- 1xxx 参数与请求 ---------------- */

    /** 参数校验失败 */
    PARAM_INVALID(1001, 400, "提交内容不完整，请检查必填项"),
    /** 不支持的文件格式 */
    UNSUPPORTED_FORMAT(1002, 400, "不支持该文件格式"),
    /** 文件超出大小限制 */
    FILE_TOO_LARGE(1003, 413, "文件过大，请压缩后重试"),
    /** 必填参数缺失 */
    PARAM_MISSING(1004, 400, "缺少必要参数"),
    /** 分页参数非法 */
    PAGE_INVALID(1005, 400, "分页参数不正确"),
    /** 坐标或几何格式非法 */
    GEOMETRY_FORMAT_INVALID(1006, 400, "坐标格式不正确"),
    /** 时间范围非法 */
    TIME_RANGE_INVALID(1007, 400, "时间范围不正确"),
    /** 幂等键重复提交 */
    IDEMPOTENT_DUPLICATE(1008, 409, "请勿重复提交"),
    /** 枚举取值非法 */
    ENUM_INVALID(1009, 400, "参数取值不合法"),
    /** 请求体过大 */
    PAYLOAD_TOO_LARGE(1010, 413, "请求内容过大"),
    /** 请求频率超限 */
    RATE_LIMITED(1011, 429, "操作过于频繁，请稍后重试"),

    /* ---------------- 2xxx 空间数据与任务 ---------------- */

    /** 空间数据解析失败 */
    SPATIAL_PARSE_FAILED(2001, 422, "数据解析失败，请检查文件"),
    /** 坐标系识别失败 */
    CRS_RECOGNIZE_FAILED(2002, 422, "坐标系无法识别，请手动指定"),
    /** 任务执行失败 */
    TASK_EXECUTE_FAILED(2003, 500, "处理失败，请查看任务日志"),
    /** 几何质量校验失败 */
    GEOMETRY_VALIDATE_FAILED(2004, 422, "几何数据存在问题"),
    /** 坐标系与目标不一致 */
    CRS_MISMATCH(2005, 422, "坐标系不匹配"),
    /** 图层编码或表名已存在 */
    LAYER_DUPLICATE(2006, 409, "图层编码已存在"),
    /** 图层不存在或已停用 */
    LAYER_NOT_FOUND(2007, 404, "图层不存在或已停用"),
    /** 属性模板不存在或字段不匹配 */
    TEMPLATE_MISMATCH(2008, 422, "属性模板不匹配"),
    /** 要素不存在 */
    FEATURE_NOT_FOUND(2009, 404, "要素不存在"),
    /** 几何为空或坐标越界 */
    GEOMETRY_EMPTY_OR_OUT_OF_BOUNDS(2010, 422, "几何数据无效"),
    /** 空间查询执行失败 */
    SPATIAL_QUERY_FAILED(2011, 500, "查询失败，请缩小范围"),
    /** 任务状态不允许该操作 */
    TASK_STATE_ILLEGAL(2012, 409, "当前状态不支持该操作"),
    /** 压缩包结构非法 */
    ARCHIVE_INVALID(2013, 422, "压缩包结构不正确"),
    /** 外部工具执行失败 */
    EXTERNAL_TOOL_FAILED(2014, 500, "处理工具执行失败"),
    /** 转换产物校验失败 */
    CONVERT_PRODUCT_INVALID(2015, 500, "转换结果异常"),
    /** 服务发布失败 */
    PUBLISH_FAILED(2016, 500, "服务发布失败"),
    /** 检索命中超过上限 */
    SEARCH_OVERFLOW(2017, 422, "结果过多，请缩小范围"),
    /** 导出生成失败 */
    EXPORT_FAILED(2018, 500, "导出失败，请重试"),
    /** 文件完整性校验失败 */
    FILE_INTEGRITY_FAILED(2019, 422, "文件校验失败"),
    /** 分片缺失或乱序 */
    CHUNK_MISSING(2020, 409, "上传中断，请重新上传"),
    /** 属性字段超出模板定义 */
    FIELD_NOT_IN_TEMPLATE(2021, 422, "字段不在模板内"),
    /** 数据资产被引用不可删除 */
    ASSET_REFERENCED(2022, 409, "数据被引用，无法删除"),
    /** 任务排队超时 */
    TASK_QUEUE_TIMEOUT(2023, 500, "排队超时，请稍后重试或减少批量"),
    /** 任务执行超时 */
    /** 任务不存在（开放接口 API-906 查询用） */
    TASK_NOT_FOUND(2025, 404, "任务不存在"),
    TASK_EXECUTE_TIMEOUT(2024, 500, "处理超时，请缩小数据范围后重试"),

    /* ---------------- 3xxx 权限与配额 ---------------- */

    /** 配额超限 */
    QUOTA_EXCEEDED(3001, 429, "任务排队已满，请稍后重试"),
    /** 无图层读取权限 */
    LAYER_READ_DENIED(3002, 403, "无权访问该图层"),
    /** 无图层编辑权限 */
    LAYER_EDIT_DENIED(3003, 403, "无权修改该图层"),
    /** 越权访问资源 */
    RESOURCE_FORBIDDEN(3004, 403, "无权访问该资源"),
    /** 数据权限范围不足 */
    DATA_SCOPE_DENIED(3005, 403, "数据权限不足"),
    /** 应用签名校验失败 */
    APP_SIGNATURE_INVALID(3006, 401, "应用认证失败"),

    /* ---------------- 5xxx 服务异常 ---------------- */

    /** 服务内部异常 */
    INTERNAL_ERROR(5001, 500, "服务异常，请稍后重试"),
    /** 依赖服务不可用 */
    DEPENDENCY_UNAVAILABLE(5002, 503, "依赖服务不可用"),
    /** 请求处理超时 */
    REQUEST_TIMEOUT(5003, 504, "处理超时，请稍后重试"),
    /** 并发冲突 */
    CONCURRENT_CONFLICT(5004, 409, "数据已被他人修改，请刷新"),
    /** 降级中功能不可用 */
    DEGRADED(5005, 503, "功能暂时不可用");

    private final int code;
    private final int httpStatus;
    private final String message;

    GisErrorCode(int code, int httpStatus, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public String getMessage() {
        return message;
    }

    /**
     * 按业务码反查错误码枚举，未登记返回 {@link #INTERNAL_ERROR}。
     *
     * @param code 业务码
     * @return 对应错误码
     */
    public static GisErrorCode of(int code) {
        for (GisErrorCode value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return INTERNAL_ERROR;
    }
}
