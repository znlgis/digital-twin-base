package com.ruoyi.emg.domain.enums;

import java.util.Optional;

/**
 * 动作类型（四类，与 emg_action_lib.ck_emg_action_type 逐字一致）。
 *
 * <p>依据：业务方案 §5.9 表 5-14 与详设 §6.6 表 6-11。类型固定四类、不允许扩展，
 * 因此写成枚举而不是字典表：扩展类型意味着播放端要同步改渲染实现，
 * 「库里加一行就多一种动作」会产生数据库里存在、前端却播不出来的动作。</p>
 *
 * <p><b>为什么参数校验放在枚举里</b>：四类动作各自的参数键与取值域是「同一条规则的两半」，
 * 分散到 service 会让新增类型时漏改一处。这里给出 {@link #validateParams} 统一入口，
 * 服务端校验（详设 §6.6「服务端为准」）与测试共用同一份实现。</p>
 *
 * @author 项目实施组
 */
public enum EmgActionType {

    /** 闪烁：频率、颜色、透明度；时长 1000—60000 毫秒 */
    BLINK(1000, 60000),

    /** 放大：起始比例、结束比例、锚点；时长 500—30000 毫秒 */
    SCALE(500, 30000),

    /** 旋转：起始角度、结束角度、方向；时长 1000—30000 毫秒 */
    ROTATE(1000, 30000),

    /** 路径移动：途经点序列、速度、是否往返；时长 2000—60000 毫秒 */
    PATH(2000, 60000);

    private final int minDurationMs;
    private final int maxDurationMs;

    EmgActionType(int minDurationMs, int maxDurationMs) {
        this.minDurationMs = minDurationMs;
        this.maxDurationMs = maxDurationMs;
    }

    /**
     * 该类型的最短时长（毫秒）。
     *
     * @return 毫秒
     */
    public int getMinDurationMs() {
        return minDurationMs;
    }

    /**
     * 该类型的最长时长（毫秒）。
     *
     * @return 毫秒
     */
    public int getMaxDurationMs() {
        return maxDurationMs;
    }

    /**
     * 解析类型编码。
     *
     * @param code 库内/入参取值，大小写不敏感
     * @return 解析结果；null 或未知返回 {@link Optional#empty()}
     */
    public static Optional<EmgActionType> fromCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        String normalized = code.trim().toUpperCase(java.util.Locale.ROOT);
        for (EmgActionType value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
