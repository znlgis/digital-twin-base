package com.ruoyi.emg.domain.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 事件类型编码测试。
 *
 * <p>依据：详设 V1.0 §14.2 emg_event_type 字典 + B0 任务书的房间号规则
 * （事件类型编码 + 8 位日期 + 4 位序列）。编码必须能安全拼进房间号，
 * 因此这里重点测「哪些输入会被归一化、哪些会被拒绝」。</p>
 *
 * @author 项目实施组
 */
class EmgEventTypeTest {

    @Test
    @DisplayName("内置类型可用编码、小写编码与中文标签解析")
    void resolve_builtin() {
        assertThat(EmgEventType.resolve("FIRE")).contains(EmgEventType.FIRE);
        assertThat(EmgEventType.resolve("fire")).contains(EmgEventType.FIRE);
        assertThat(EmgEventType.resolve("火灾")).contains(EmgEventType.FIRE);
        assertThat(EmgEventType.resolve("危化品")).contains(EmgEventType.HAZMAT);
        assertThat(EmgEventType.resolve("不存在的类型")).isEmpty();
        assertThat(EmgEventType.resolve("")).isEmpty();
        assertThat(EmgEventType.resolve(null)).isEmpty();
    }

    @Test
    @DisplayName("归一化为房间号前缀：内置取枚举名，自定义取大写")
    void normalize_code() {
        assertThat(EmgEventType.normalizeCode("火灾")).contains("FIRE");
        assertThat(EmgEventType.normalizeCode("hazmat")).contains("HAZMAT");
        assertThat(EmgEventType.normalizeCode("quake2")).contains("QUAKE2");
        assertThat(EmgEventType.normalizeCode("中文编码")).isEmpty();
        assertThat(EmgEventType.normalizeCode(null)).isEmpty();
    }

    @Test
    @DisplayName("编码规则：2—8 位、首字符为字母、仅大写字母与数字")
    void code_rule() {
        assertThat(EmgEventType.isValidCode("AB")).isTrue();
        assertThat(EmgEventType.isValidCode("A1234567")).isTrue();
        assertThat(EmgEventType.isValidCode("A")).isFalse();
        assertThat(EmgEventType.isValidCode("A12345678")).isFalse();
        assertThat(EmgEventType.isValidCode("1AB")).isFalse();
        assertThat(EmgEventType.isValidCode("A-B")).isFalse();
        assertThat(EmgEventType.isValidCode("ab")).isFalse();
        assertThat(EmgEventType.isValidCode(null)).isFalse();
    }
}
