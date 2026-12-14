package com.ruoyi.emg.domain.enums;

import java.util.Optional;

/**
 * 实时消息类型（17 类）。
 *
 * <p>依据：详设 V1.0 §6.10 表 6-18 与 §14.4 消息类型全表。类型名与文档逐字一致，
 * 前端按字符串分发（§7.3 表 7-4），因此枚举名就是协议名，不允许改写成别的写法。</p>
 *
 * <p><b>为什么把方向也放进枚举</b>：握手后服务端要校验客户端发来的类型是否在
 * 「双向/客户端到服务端」范围内。方向若只写在文档里，服务端就只能放行全部类型，
 * 客户端随手发一个 PLOT_ADD 也能进广播流程；把方向编码进枚举后，
 * 非法方向的报文可以直接丢弃并计一次协议错误（§14.4 三条通用规则之二）。</p>
 *
 * <p><b>LEGACY 映射</b>：补拉接口要把留痕 op_type 映射成消息类型，
 * 映射规则集中在 {@link #fromOpType(String)}，避免 P3 实现时另写一份。</p>
 *
 * @author 项目实施组
 */
public enum EmgWsMessageType {

    /** 房间状态：连接建立、状态变化时下发 */
    ROOM_STATE(Direction.SERVER_TO_CLIENT),

    /** 成员加入 */
    MEMBER_JOIN(Direction.SERVER_TO_CLIENT),

    /** 成员离开或踢出 */
    MEMBER_LEAVE(Direction.SERVER_TO_CLIENT),

    /** 成员权限变更 */
    MEMBER_PERM(Direction.SERVER_TO_CLIENT),

    /** 新增图形 */
    PLOT_ADD(Direction.SERVER_TO_CLIENT),

    /** 修改图形 */
    PLOT_UPDATE(Direction.SERVER_TO_CLIENT),

    /** 删除图形 */
    PLOT_DELETE(Direction.SERVER_TO_CLIENT),

    /** 显隐切换（双向） */
    PLOT_VISIBLE(Direction.BIDIRECTIONAL),

    /** 锁定或解锁（双向） */
    PLOT_LOCK(Direction.BIDIRECTIONAL),

    /** 层级调整 */
    PLOT_ZINDEX(Direction.SERVER_TO_CLIENT),

    /** 动作绑定变更 */
    PLOT_ACTION(Direction.SERVER_TO_CLIENT),

    /** 卡片模板变更 */
    PLOT_CARD(Direction.SERVER_TO_CLIENT),

    /** 留痕追加 */
    LOG_APPEND(Direction.SERVER_TO_CLIENT),

    /** 席位游标移动（双向） */
    CURSOR(Direction.BIDIRECTIONAL),

    /** 心跳（客户端到服务端） */
    PING(Direction.CLIENT_TO_SERVER),

    /** 心跳应答 */
    PONG(Direction.SERVER_TO_CLIENT),

    /** 房间关闭 */
    ROOM_CLOSE(Direction.SERVER_TO_CLIENT);

    /**
     * 消息方向。
     *
     * <p>用独立枚举而不是布尔值：后续若出现「服务端到特定席位」的定向消息，
     * 只需在 {@link Direction#allowsFromClient()} 里区分，调用方不用改。</p>
     */
    public enum Direction {

        /** 仅服务端到客户端 */
        SERVER_TO_CLIENT,

        /** 仅客户端到服务端 */
        CLIENT_TO_SERVER,

        /** 双向 */
        BIDIRECTIONAL;

        /**
         * 是否允许客户端发送该方向的类型。
         *
         * @return 允许返回 true
         */
        public boolean allowsFromClient() {
            return this == CLIENT_TO_SERVER || this == BIDIRECTIONAL;
        }
    }

    private final Direction direction;

    EmgWsMessageType(Direction direction) {
        this.direction = direction;
    }

    /**
     * 消息方向。
     *
     * @return 方向
     */
    public Direction getDirection() {
        return direction;
    }

    /**
     * 是否允许客户端发送本类型。
     *
     * @return 允许返回 true
     */
    public boolean allowsFromClient() {
        return direction.allowsFromClient();
    }

    /**
     * 按协议名解析类型。
     *
     * @param name 协议名，大小写不敏感
     * @return 解析结果；null 或未知返回 {@link Optional#empty()}（未知类型应被忽略并计数，不得断开连接）
     */
    public static Optional<EmgWsMessageType> from(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        String normalized = name.trim().toUpperCase(java.util.Locale.ROOT);
        for (EmgWsMessageType type : values()) {
            if (type.name().equals(normalized)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }

    /**
     * 把留痕操作类型映射成实时消息类型。
     *
     * <p>映射口径：</p>
     * <ul>
     *   <li>CREATE→PLOT_ADD、UPDATE/MOVE→PLOT_UPDATE、DELETE→PLOT_DELETE；</li>
     *   <li>HIDE/SHOW→PLOT_VISIBLE、LOCK/UNLOCK→PLOT_LOCK、ZINDEX→PLOT_ZINDEX、ACTION→PLOT_ACTION；</li>
     *   <li>PERM→MEMBER_PERM：emg_plot_log.op_type 只有一个 PERM，成员权限与图形授权共用该值；
     *       回放端以 payload 里的 targetType 区分。B0 只有成员权限变更会写 PERM，
     *       因此先映射到 MEMBER_PERM，P3 引入图形授权时再在 payload 中补充 targetType。</li>
     * </ul>
     *
     * @param opType 留痕操作类型（{@code EmgPlotOpType} 名称）
     * @return 对应消息类型；null 或未知返回 {@link Optional#empty()}，调用方应回退为 LOG_APPEND
     */
    public static Optional<EmgWsMessageType> fromOpType(String opType) {
        if (opType == null || opType.isBlank()) {
            return Optional.empty();
        }
        return switch (opType.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "CREATE" -> Optional.of(PLOT_ADD);
            case "UPDATE", "MOVE" -> Optional.of(PLOT_UPDATE);
            case "DELETE" -> Optional.of(PLOT_DELETE);
            case "HIDE", "SHOW" -> Optional.of(PLOT_VISIBLE);
            case "LOCK", "UNLOCK" -> Optional.of(PLOT_LOCK);
            case "ZINDEX" -> Optional.of(PLOT_ZINDEX);
            case "ACTION" -> Optional.of(PLOT_ACTION);
            case "PERM" -> Optional.of(MEMBER_PERM);
            default -> Optional.empty();
        };
    }
}
