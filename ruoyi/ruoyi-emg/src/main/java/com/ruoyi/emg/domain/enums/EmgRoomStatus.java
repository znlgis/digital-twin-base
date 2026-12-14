package com.ruoyi.emg.domain.enums;

import java.util.Optional;

/**
 * 房间状态（持久态）。
 *
 * <p>依据：V1.0 §8.1 表 8-1 与 §14.2 的 emg_room_status 字典。枚举值刻意用大写下划线，
 * 与库内 varchar 取值逐字一致，避免出现「同义不同写法」导致前端状态机与数据库约束漂移。</p>
 *
 * <h3>允许的迁移</h3>
 * <pre>
 * PENDING --开启（首个成员加入）--> OPEN
 * PENDING --到期扫描/惰性判定--> EXPIRED
 * OPEN    --房主关闭--> CLOSED
 * OPEN    --到期扫描/惰性判定--> EXPIRED
 * OPEN    --归档为方案（P4 方案域）--> ARCHIVED
 * </pre>
 *
 * <p><b>为什么 CLOSED/EXPIRED/ARCHIVED 都是终态</b>：详设 §8.1 还列了「已关闭重新开放」「已过期重新开放」，
 * 但 B0 任务书把状态迁移收敛为「待开启→进行中→已关闭」与「待开启→已过期」两条链路。
 * 重新开放需要延期、重建 Redis 元信息与席位，属于 P5 运维阶段；B0 先不给入口，
 * 只把终态固定下来，避免出现「关闭后又被一条普通更新改回 OPEN」的脏状态。
 * 若后续要开放重开，只需在 {@link #canTransitionTo} 增加一条边，调用方无需改动。</p>
 *
 * <p><b>ARCHIVED 为什么在 B0 就存在</b>：库表检查约束与前端字典都以它为一档，
 * 枚举若缺这一档，归档（P4）落库时会被反序列化拒绝；B0 不产生该状态，只保证读写兼容。</p>
 *
 * @author 项目实施组
 */
public enum EmgRoomStatus {

    /** 待开启：房间已建、成员可加入，尚未进入进行中 */
    PENDING("待开启"),

    /** 进行中：已有成员加入，可协同标绘 */
    OPEN("进行中"),

    /** 已关闭：房主主动关闭，只读，不再接受写入与连接 */
    CLOSED("已关闭"),

    /** 已过期：超过 expire_at，只读，加入与写入均被拒绝 */
    EXPIRED("已过期"),

    /** 已归档：房间已物化为方案（P4），只读 */
    ARCHIVED("已归档");

    private final String label;

    EmgRoomStatus(String label) {
        this.label = label;
    }

    /**
     * 返回中文展示名。
     *
     * @return 字典展示文案，如「进行中」
     */
    public String getLabel() {
        return label;
    }

    /**
     * 判定当前状态能否迁移到目标状态。
     *
     * <p>只做「边」的判定，不校验业务前置条件（如房主身份、是否已过期），
     * 前置条件由服务层负责：状态机只管形状，权限与时效由调用方保证。</p>
     *
     * @param target 目标状态
     * @return 允许迁移返回 true；target 为空返回 false
     */
    public boolean canTransitionTo(EmgRoomStatus target) {
        if (target == null) {
            return false;
        }
        return switch (this) {
            case PENDING -> target == OPEN || target == EXPIRED;
            case OPEN -> target == CLOSED || target == EXPIRED || target == ARCHIVED;
            case CLOSED, EXPIRED, ARCHIVED -> false;
        };
    }

    /**
     * 是否允许写入标绘数据。
     *
     * <p>只有进行中可写：待开启还没有成员与图形，已关闭/已过期/已归档都只读。</p>
     *
     * @return 可写返回 true
     */
    public boolean isWritable() {
        return this == OPEN;
    }

    /**
     * 是否允许接受新成员加入。
     *
     * <p>待开启与进行中都允许加入：待开启房间的首个非房主成员加入即是「开启」动作，
     * 若只允许 OPEN 加入，房间永远开不起来。</p>
     *
     * @return 可加入返回 true
     */
    public boolean isJoinable() {
        return this == PENDING || this == OPEN;
    }

    /**
     * 按库内字符串解析状态。
     *
     * @param code 库内取值，允许前后空白与大小写差异
     * @return 解析结果；null 或未知取值返回 {@link Optional#empty()}
     */
    public static Optional<EmgRoomStatus> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        String normalized = code.trim().toUpperCase(java.util.Locale.ROOT);
        for (EmgRoomStatus value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
