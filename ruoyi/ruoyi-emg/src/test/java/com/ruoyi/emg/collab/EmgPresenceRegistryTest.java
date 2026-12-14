package com.ruoyi.emg.collab;

import com.ruoyi.emg.domain.vo.EmgCursorVo;
import com.ruoyi.emg.support.MutableClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 在线席位注册表测试。
 *
 * <p>依据：详设 V1.0 §3.4 表 3-4（在线集合与游标 Hash）与 §14.6（游标不写留痕）。</p>
 *
 * @author 项目实施组
 */
class EmgPresenceRegistryTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-13T10:00:00Z"));
    private final EmgPresenceRegistry registry = new EmgPresenceRegistry(clock);

    @Test
    @DisplayName("上下线维护在线人数，房间隔离")
    void online_counts() {
        registry.online("ROOM-A", 1L);
        registry.online("ROOM-A", 2L);
        registry.online("ROOM-B", 3L);
        assertThat(registry.onlineCount("ROOM-A")).isEqualTo(2);
        assertThat(registry.isOnline("ROOM-A", 1L)).isTrue();
        registry.offline("ROOM-A", 1L);
        assertThat(registry.onlineCount("ROOM-A")).isEqualTo(1);
        assertThat(registry.isOnline("ROOM-A", 1L)).isFalse();
        assertThat(registry.onlineCount("ROOM-B")).isEqualTo(1);
    }

    @Test
    @DisplayName("游标按用户覆盖写入，离线时清理")
    void cursor_upsert_and_cleanup() {
        registry.online("ROOM-A", 1L);
        registry.updateCursor("ROOM-A", 1L, "张三", 104.1, 30.6);
        registry.updateCursor("ROOM-A", 1L, "张三", 104.2, 30.7);
        List<EmgCursorVo> cursors = registry.cursors("ROOM-A");
        assertThat(cursors).hasSize(1);
        assertThat(cursors.get(0).x()).isEqualTo(104.2);
        registry.offline("ROOM-A", 1L);
        assertThat(registry.cursors("ROOM-A")).isEmpty();
    }

    @Test
    @DisplayName("多个游标按更新时间倒序")
    void cursor_ordering() {
        registry.updateCursor("ROOM-A", 1L, "甲", 1.0, 1.0);
        clock.advance(Duration.ofSeconds(5));
        registry.updateCursor("ROOM-A", 2L, "乙", 2.0, 2.0);
        List<EmgCursorVo> cursors = registry.cursors("ROOM-A");
        assertThat(cursors).extracting(EmgCursorVo::userId).containsExactly(2L, 1L);
    }

    @Test
    @DisplayName("空房间返回空集合而不是 null")
    void empty_room() {
        assertThat(registry.cursors("ROOM-X")).isEmpty();
        assertThat(registry.onlineCount("ROOM-X")).isZero();
    }
}
