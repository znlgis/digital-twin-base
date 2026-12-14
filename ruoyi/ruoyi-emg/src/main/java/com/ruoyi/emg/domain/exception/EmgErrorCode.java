package com.ruoyi.emg.domain.exception;

/**
 * 业务错误码（6xxx）。
 *
 * <p>依据：业务方案 V1.0 §14.1 表 14-1/14-2/14-3（含义、典型场景、建议提示）与详设 V1.0 §14.1。
 * 编码空间三段互不重叠，<b>不得插号、借号或跨册改动同一编号的语义</b>；
 * 新增错误码只能在所属段尾部追加，并同步更新两册文档。</p>
 *
 * <h3>为什么把「建议提示」放进枚举</h3>
 * 方案 §14.1 明确「前端按业务码映射中文文案」，详设 §14.1 又要求「禁止在业务代码中散落字面量数字」。
 * 两句话合起来的实现口径只有一个：错误码是唯一事实源，含义用于日志与排障，
 * 建议提示是直接可展示给用户的中文文案。若只存数字而把文案临时拼在抛出点，
 * 同一个码在不同接口会出现不同措辞，前端文案表就永远对不齐。</p>
 *
 * <h3>HTTP 状态映射</h3>
 * 方案 §14.1 末段给出与表 14-1「HTTP 状态」列并不完全一致的收敛规则：
 * 只有 6001/6018→400、6004/6007-6010/6016/6017→403、6011/6020/6023/6025→404、
 * 6013/6019/6026→409、6031→410、6032→502，其余业务码一律 200 且业务码放在响应体。
 * 两处冲突时以本节末段为准（它是「前端统一拦截器与网关日志两侧一致」的实施口径），
 * 表 14-1 的状态列只作参考。{@link #resolveHttpStatus(int)} 是这条规则的唯一实现，
 * 并由 {@code EmgErrorCodeTest} 逐码断言，防止有人改表忘改代码。</p>
 *
 * <p><b>为什么不复用 RuoYi 的 ServiceException</b>：ServiceException 只带 int 码与消息，
 * 没有三段语义与建议提示，也没有 6xxx 段的 HTTP 收敛规则；直接复用会迫使每个抛出点
 * 自己拼文案并自己决定状态码，与「错误码是唯一事实源」相反。</p>
 *
 * @author 项目实施组
 */
public enum EmgErrorCode {

    /* ---------------- 6001—6032 业务语义段（方案表 14-1） ---------------- */

    /** 参数校验失败或必填缺失：建房参数为空、区划码格式错 */
    PARAM_INVALID(6001, "参数校验失败或必填缺失", "请检查填写内容"),

    /** 房间已关闭：对已关闭房间发起标绘 */
    ROOM_CLOSED(6002, "房间已关闭", "房间已关闭，仅可查看"),

    /** 房间已过期：超过 expire_at 后访问 */
    ROOM_EXPIRED(6003, "房间已过期", "房间已过期，请联系房主"),

    /** 房间口令错误：加入时口令不匹配 */
    ROOM_PASSWORD_WRONG(6004, "房间口令错误", "口令错误，请重试"),

    /** 口令错误次数超限：连续 5 次失败 */
    ROOM_PASSWORD_LOCKED(6005, "口令错误次数超限", "已锁定，请 5 分钟后再试"),

    /** 房间成员已满：超过 max_members */
    ROOM_MEMBER_FULL(6006, "房间成员已满", "房间人数已满"),

    /** 非房间成员或成员不存在：未加入即访问 */
    NOT_ROOM_MEMBER(6007, "非房间成员或成员不存在", "你不在该房间中"),

    /** 权限不足：越级调整成员或房主权限 */
    PERMISSION_DENIED(6008, "权限不足", "当前权限不足"),

    /** 成员已被移除：被移除后重连 */
    MEMBER_REMOVED(6009, "成员已被移除", "你已被移出该房间"),

    /** 邀请令牌无效或过期：使用过期令牌加入 */
    INVITE_INVALID(6010, "邀请令牌无效或过期", "邀请已失效，请重新获取"),

    /** 图形不存在：操作已删除图形 */
    PLOT_NOT_FOUND(6011, "图形不存在", "图形不存在或已删除"),

    /** 图形已锁定：修改锁定图形 */
    PLOT_LOCKED(6012, "图形已锁定", "图形已锁定，请先解锁"),

    /** 图形版本冲突：并发修改同一图形 */
    PLOT_VERSION_CONFLICT(6013, "图形版本冲突", "图形已被他人修改"),

    /** 图形数量超限：超过单房间 5000 */
    PLOT_LIMIT_EXCEEDED(6014, "图形数量超限", "图形数量已达上限"),

    /** 图形类型不支持：plot_type 非法 */
    PLOT_TYPE_UNSUPPORTED(6015, "图形类型不支持", "不支持的图形类型"),

    /** 无图形编辑权限：受限图形被修改 */
    PLOT_EDIT_DENIED(6016, "无图形编辑权限", "无编辑权限"),

    /** 图形无查看权限：越权读取图形 */
    PLOT_VIEW_DENIED(6017, "图形无查看权限", "无权查看该图形"),

    /** 取值越界或批量数量超限：层级越界、批量超 200 */
    VALUE_OUT_OF_RANGE(6018, "取值越界或批量数量超限", "超出允许范围"),

    /** 动作绑定已存在：重复绑定未选择覆盖 */
    ACTION_BIND_EXISTS(6019, "动作绑定已存在", "已绑定动作，是否覆盖"),

    /** 图标不存在或已停用：引用停用图标 */
    ICON_NOT_FOUND(6020, "图标不存在或已停用", "图标不可用"),

    /** 图标文件格式不支持：上传非 SVG 或 PNG */
    ICON_FORMAT_UNSUPPORTED(6021, "图标文件格式不支持", "仅支持 SVG 与 PNG"),

    /** 图标被引用不可删除：删除在用图标 */
    ICON_REFERENCED(6022, "图标被引用不可删除", "图标正在使用，无法删除"),

    /** 模板不存在：引用已删模板 */
    TEMPLATE_NOT_FOUND(6023, "模板不存在", "模板不存在"),

    /** 模板字段校验失败：字段超过 12 个 */
    TEMPLATE_FIELD_INVALID(6024, "模板字段校验失败", "模板配置不合法"),

    /** 方案不存在：访问已删方案 */
    SCHEME_NOT_FOUND(6025, "方案不存在", "方案不存在"),

    /** 方案状态不允许该操作：共享中方案直接删除 */
    SCHEME_STATE_ILLEGAL(6026, "方案状态不允许该操作", "当前状态不支持该操作"),

    /** 版本快照生成失败：快照序列化异常 */
    SNAPSHOT_FAILED(6027, "版本快照生成失败", "归档失败，请重试"),

    /** 版本快照超过体积上限：快照超过 20MB */
    SNAPSHOT_TOO_LARGE(6028, "版本快照超过体积上限", "方案过大，请精简后归档"),

    /** 共享目标无效：共享给不存在部门 */
    SHARE_TARGET_INVALID(6029, "共享目标无效", "共享对象无效"),

    /** 留痕序号越界：回放序号超过最大 seq */
    REPLAY_SEQ_OUT_OF_RANGE(6030, "留痕序号越界", "回放位置超出范围"),

    /** 实时通道未连接或消息过期：补拉区间已被清理 */
    CHANNEL_RESET(6031, "实时通道未连接或消息过期", "连接已重置，正在恢复"),

    /** 平台能力调用失败：SPI 超时或异常 */
    PLATFORM_UNAVAILABLE(6032, "平台能力调用失败", "平台服务暂不可用"),

    /* ---------------- 6101—6110 通用传输段（方案表 14-2） ---------------- */

    /** 参数校验失败：必填缺失或格式不符 */
    TRANSPORT_PARAM_INVALID(6101, "参数校验失败", "请检查填写内容"),

    /** 请求体格式错误：JSON 解析失败或字段类型不匹配 */
    TRANSPORT_BODY_INVALID(6102, "请求体格式错误", "请求内容不合法"),

    /** 分页参数非法：pageSize 超过 200 或页码小于 1 */
    TRANSPORT_PAGE_INVALID(6103, "分页参数非法", "分页参数不正确"),

    /** 重复提交：幂等键重复或唯一约束冲突 */
    TRANSPORT_DUPLICATE(6104, "重复提交", "请勿重复提交"),

    /** 请求过于频繁：触发接口限流 */
    TRANSPORT_RATE_LIMITED(6105, "请求过于频繁", "操作过于频繁，请稍后重试"),

    /** 文件格式或大小不合法：上传类型或体积超限 */
    TRANSPORT_FILE_INVALID(6106, "文件格式或大小不合法", "文件格式不支持或体积超限"),

    /** 内容安全校验未通过：SVG 含脚本或位图伪装 */
    TRANSPORT_CONTENT_UNSAFE(6107, "内容安全校验未通过", "文件内容不安全"),

    /** 字段长度或取值越界：名称超长、数值越界 */
    TRANSPORT_FIELD_OUT_OF_RANGE(6108, "字段长度或取值越界", "填写内容超出允许范围"),

    /** 时间范围非法：起始晚于结束或跨度过大 */
    TRANSPORT_TIME_RANGE_INVALID(6109, "时间范围非法", "时间范围不正确"),

    /** 批量条数超出上限：批量操作超过 500 条 */
    TRANSPORT_BATCH_TOO_LARGE(6110, "批量条数超出上限", "单次批量条数超限"),

    /* ---------------- 6111—6119 业务补充段（方案表 14-3） ---------------- */

    /** 房间不存在：房间号查无记录或已物理删除 */
    ROOM_NOT_FOUND(6111, "房间不存在", "房间不存在"),

    /** 加入申请待审批：房间需审批且尚未通过 */
    JOIN_PENDING_APPROVAL(6112, "加入申请待审批", "加入申请待审批"),

    /** 席位被禁止操作：席位处于只读或临时禁写 */
    SEAT_FORBIDDEN(6113, "席位被禁止操作", "当前席位不可操作"),

    /** 数据不存在或不可见：方案、版本、卡片不存在或无权查看 */
    DATA_NOT_VISIBLE(6114, "数据不存在或不可见", "数据不存在或无权查看"),

    /** 图形几何非法：空几何、未闭合环、零面积 */
    PLOT_GEOMETRY_INVALID(6115, "图形几何非法", "图形数据无效"),

    /** 授权记录不存在：共享或图形权限记录缺失 */
    GRANT_NOT_FOUND(6116, "授权记录不存在", "授权记录不存在"),

    /** 邀请目标不存在：用户、部门或角色查无 */
    INVITE_TARGET_NOT_FOUND(6117, "邀请目标不存在", "邀请对象无效"),

    /** 动作被引用不可删除：存在 emg_plot_action 引用 */
    ACTION_REFERENCED(6118, "动作被引用不可删除", "动作正在使用，无法删除"),

    /** 快照或模板处理失败：序列化、上传或校验失败 */
    SNAPSHOT_OR_TEMPLATE_FAILED(6119, "快照或模板处理失败", "处理失败，请重试");

    private final int code;
    private final String meaning;
    private final String suggestion;
    private final int httpStatus;

    EmgErrorCode(int code, String meaning, String suggestion) {
        this.code = code;
        this.meaning = meaning;
        this.suggestion = suggestion;
        this.httpStatus = resolveHttpStatus(code);
    }

    /**
     * 按业务码推导 HTTP 状态。
     *
     * <p>实现方案 §14.1 末段的收敛规则。刻意写成显式列举而不是区间判断：
     * 规则本身就是一张白名单，用区间写法会让「新增一个 404 语义的码」悄悄落进「其余 200」，
     * 联调时表现为前端拿到了 200 却只有错误体，问题很难定位。</p>
     *
     * @param code 业务码
     * @return 应返回的 HTTP 状态码；未列入白名单的一律 200
     */
    public static int resolveHttpStatus(int code) {
        return switch (code) {
            case 6001, 6018 -> 400;
            case 6004, 6007, 6008, 6009, 6010, 6016, 6017 -> 403;
            case 6011, 6020, 6023, 6025 -> 404;
            case 6013, 6019, 6026 -> 409;
            case 6031 -> 410;
            case 6032 -> 502;
            default -> 200;
        };
    }

    /**
     * 业务码数值。
     *
     * @return 6xxx 数值
     */
    public int getCode() {
        return code;
    }

    /**
     * 含义（用于日志、接口文档与排障，不直接展示给用户）。
     *
     * @return 如「房间已关闭」
     */
    public String getMeaning() {
        return meaning;
    }

    /**
     * 建议提示（直接展示给用户的中文文案）。
     *
     * @return 如「房间已关闭，仅可查看」
     */
    public String getSuggestion() {
        return suggestion;
    }

    /**
     * 该错误码应返回的 HTTP 状态。
     *
     * @return 400/403/404/409/410/502 或 200
     */
    public int getHttpStatus() {
        return httpStatus;
    }

    /**
     * 是否属于业务语义段（6001—6032）。
     *
     * @return 属于返回 true
     */
    public boolean isBusinessSemantic() {
        return code >= 6001 && code <= 6032;
    }

    /**
     * 是否属于通用传输段（6101—6110）。
     *
     * @return 属于返回 true
     */
    public boolean isTransport() {
        return code >= 6101 && code <= 6110;
    }

    /**
     * 是否属于业务补充段（6111—6119）。
     *
     * @return 属于返回 true
     */
    public boolean isBusinessSupplement() {
        return code >= 6111 && code <= 6119;
    }

    /**
     * 按数值反查错误码。
     *
     * <p>未登记时返回空而不是兜底成 6032：码表是契约，静默兜底会把「码表漏登记」
     * 伪装成「平台不可用」，排障时会顺着 6032 去查平台能力，方向完全错。</p>
     *
     * @param code 业务码
     * @return 对应枚举；未登记返回 {@link java.util.Optional#empty()}
     */
    public static java.util.Optional<EmgErrorCode> of(int code) {
        for (EmgErrorCode value : values()) {
            if (value.code == code) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }
}
