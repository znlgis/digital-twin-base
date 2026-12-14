package com.ruoyi.emg.domain.enums;

import java.util.Optional;

/**
 * 库域资源作用域（SYSTEM 系统预置 / PERSONAL 个人）。
 *
 * <p>依据：业务方案 §5.8 表 5-12「系统图标全员可见、个性图标仅上传者与部门可见」与
 * §5.7「模板分系统预置与自定义两类」。用枚举而不是布尔 {@code builtin}：
 * 作用域同时决定「可见范围」与「能否删除」两件事，布尔只能表达后者，
 * 且以后若出现「部门级」共享作用域，枚举加一档即可，布尔要改所有调用点。</p>
 *
 * @author 项目实施组
 */
public enum EmgLibraryScope {

    /** 系统预置：全员可见；系统模板不可删除只能停用 */
    SYSTEM,

    /** 个人：仅属主与其部门可见 */
    PERSONAL;

    /**
     * 解析作用域。
     *
     * @param code 取值
     * @return 解析结果；null 或未知返回空
     */
    public static Optional<EmgLibraryScope> fromCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        String normalized = code.trim().toUpperCase(java.util.Locale.ROOT);
        for (EmgLibraryScope value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
