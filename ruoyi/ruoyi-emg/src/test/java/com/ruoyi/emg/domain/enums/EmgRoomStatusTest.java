package com.ruoyi.emg.domain.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 房间状态机测试。
 *
 * <p>依据：B0 任务书的状态约束与详设 V1.0 §8.1 表 8-1。状态机的价值不在「允许什么」，
 * 而在「拒绝什么」：所有未列出的迁移必须为 false，否则一条普通的更新就能把已关闭房间改回进行中。</p>
 *
 * @author 项目实施组
 */
class EmgRoomStatusTest {

    @Test
    @DisplayName("允许的迁移：待开启→进行中→已关闭，待开启/进行中→已过期，进行中→已归档")
    void allowed_transitions() {
        assertThat(EmgRoomStatus.PENDING.canTransitionTo(EmgRoomStatus.OPEN)).isTrue();
        assertThat(EmgRoomStatus.PENDING.canTransitionTo(EmgRoomStatus.EXPIRED)).isTrue();
        assertThat(EmgRoomStatus.OPEN.canTransitionTo(EmgRoomStatus.CLOSED)).isTrue();
        assertThat(EmgRoomStatus.OPEN.canTransitionTo(EmgRoomStatus.EXPIRED)).isTrue();
        assertThat(EmgRoomStatus.OPEN.canTransitionTo(EmgRoomStatus.ARCHIVED)).isTrue();
    }

    @Test
    @DisplayName("终态不可再迁移")
    void terminal_states_reject_all() {
        for (EmgRoomStatus target : EmgRoomStatus.values()) {
            assertThat(EmgRoomStatus.CLOSED.canTransitionTo(target)).isFalse();
            assertThat(EmgRoomStatus.EXPIRED.canTransitionTo(target)).isFalse();
            assertThat(EmgRoomStatus.ARCHIVED.canTransitionTo(target)).isFalse();
        }
    }

    @Test
    @DisplayName("禁止跳级与回退：进行中不可回待开启、待开启不可直接关闭")
    void no_skip_or_rollback() {
        assertThat(EmgRoomStatus.OPEN.canTransitionTo(EmgRoomStatus.PENDING)).isFalse();
        assertThat(EmgRoomStatus.PENDING.canTransitionTo(EmgRoomStatus.CLOSED)).isFalse();
        assertThat(EmgRoomStatus.PENDING.canTransitionTo(EmgRoomStatus.ARCHIVED)).isFalse();
        assertThat(EmgRoomStatus.OPEN.canTransitionTo(EmgRoomStatus.OPEN)).isFalse();
        assertThat(EmgRoomStatus.PENDING.canTransitionTo(null)).isFalse();
    }

    @Test
    @DisplayName("可写只在进行中；可加入为待开启与进行中")
    void writable_and_joinable() {
        assertThat(EmgRoomStatus.OPEN.isWritable()).isTrue();
        assertThat(EmgRoomStatus.PENDING.isWritable()).isFalse();
        assertThat(EmgRoomStatus.CLOSED.isWritable()).isFalse();
        assertThat(EmgRoomStatus.PENDING.isJoinable()).isTrue();
        assertThat(EmgRoomStatus.OPEN.isJoinable()).isTrue();
        assertThat(EmgRoomStatus.EXPIRED.isJoinable()).isFalse();
    }

    @Test
    @DisplayName("按库内字符串解析，大小写与空白容错")
    void parse_from_code() {
        assertThat(EmgRoomStatus.fromCode("open")).contains(EmgRoomStatus.OPEN);
        assertThat(EmgRoomStatus.fromCode("  EXPIRED ")).contains(EmgRoomStatus.EXPIRED);
        assertThat(EmgRoomStatus.fromCode("UNKNOWN")).isEmpty();
        assertThat(EmgRoomStatus.fromCode(null)).isEmpty();
    }
}
