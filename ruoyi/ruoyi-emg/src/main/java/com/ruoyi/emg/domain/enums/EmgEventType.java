package com.ruoyi.emg.domain.enums;

import java.util.Locale;
import java.util.Optional;

/**
 * 内置事件类型与房间号前缀。
 *
 * <p>依据：V1.0 §14.2 的 emg_event_type 字典（危化品、火灾、内涝、地质、交通等）与
 * §5.3「房间号为前缀加日期加随机串」。B0 任务书把房间号规则收紧为
 * 「事件类型编码 + 8 位日期 + 4 位序列」，因此事件类型必须有稳定的 ASCII 编码：
 * 中文字典值直接拼进房间号会出现 URL 编码、宽度与大小写歧义。</p>
 *
 * <p><b>为什么既保留中文标签又允许自定义编码</b>：字典由业务管理员维护（§14.2），
 * 实施期内不可能把所有类型穷举进枚举。内置值负责「开箱即用 + 房间号前缀稳定」，
 * 自定义类型由 {@link #isValidCode(String)} 放行，房间号用其编码原样拼接。
 * 校验逻辑不依赖 {@code IDictSpi} 是否可用，平台字典服务故障时建房仍能完成（§3.10 降级原则）。</p>
 *
 * @author 项目实施组
 */
public enum EmgEventType {

    /** 火灾 */
    FIRE("火灾"),

    /** 危化品事故 */
    HAZMAT("危化品"),

    /** 城市内涝 */
    FLOOD("内涝"),

    /** 地质灾害 */
    GEO("地质灾害"),

    /** 交通事故 */
    TRAFFIC("交通"),

    /** 社会安全事件 */
    SAFETY("社会安全"),

    /** 公共卫生事件 */
    HEALTH("公共卫生"),

    /** 其他 */
    OTHER("其他");

    private final String label;

    EmgEventType(String label) {
        this.label = label;
    }

    /**
     * 返回中文展示名。
     *
     * @return 如「危化品」
     */
    public String getLabel() {
        return label;
    }

    /**
     * 解析事件类型编码或中文标签。
     *
     * <p>同时接受编码（FIRE）、编码小写（fire）与中文标签（火灾）三种写法：
     * 管理端下拉提交编码，历史数据或联调脚本可能提交中文，统一在入口归一化，
     * 避免「同一种类型两种写法」在库里并存。</p>
     *
     * @param raw 原始取值
     * @return 解析结果；null 或无法识别返回 {@link Optional#empty()}
     */
    public static Optional<EmgEventType> resolve(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String value = raw.trim();
        for (EmgEventType type : values()) {
            if (type.name().equalsIgnoreCase(value) || type.label.equals(value)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }

    /**
     * 判定字符串能否作为事件类型编码拼进房间号。
     *
     * <p>规则：2—8 位大写字母或数字，首字符必须是字母。限制长度是因为 room_no 为 varchar(32)，
     * 编码最长 8 位 + 日期 8 位 + 序列 4 位 = 20 位，留出余量给后续规则演进。</p>
     *
     * @param code 候选编码
     * @return 合法返回 true
     */
    public static boolean isValidCode(String code) {
        if (code == null) {
            return false;
        }
        String value = code.trim();
        if (value.length() < 2 || value.length() > 8) {
            return false;
        }
        if (!Character.isLetter(value.charAt(0))) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!(c >= 'A' && c <= 'Z') && !(c >= '0' && c <= '9')) {
                return false;
            }
        }
        return true;
    }

    /**
     * 把入参归一化为房间号可用的编码。
     *
     * <p>已是合法编码则原样返回（保持管理员自定义编码不变），
     * 中文标签或小写编码转成大写编码，无法识别返回空。</p>
     *
     * @param raw 原始事件类型取值
     * @return 编码；无法识别返回 {@link Optional#empty()}
     */
    public static Optional<String> normalizeCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        Optional<EmgEventType> builtin = resolve(raw);
        if (builtin.isPresent()) {
            return Optional.of(builtin.get().name());
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        return isValidCode(upper) ? Optional.of(upper) : Optional.empty();
    }
}
