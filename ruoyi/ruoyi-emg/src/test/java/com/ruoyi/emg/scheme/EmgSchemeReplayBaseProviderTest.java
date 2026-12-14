package com.ruoyi.emg.scheme;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgScheme;
import com.ruoyi.emg.domain.entity.EmgSchemeVersion;
import com.ruoyi.emg.mapper.EmgSchemeMapper;
import com.ruoyi.emg.mapper.EmgSchemeVersionMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 回放首帧底图提供者测试（E804 的方案域实现）。
 *
 * <p>覆盖任务书要求的「E804 快照首帧」：有方案版本时返回 mode=SNAPSHOT 与快照图形；
 * 无房间/无方案/无快照时返回 mode=EMPTY 且带 reason（不返回 null）。</p>
 *
 * @author 项目实施组
 */
class EmgSchemeReplayBaseProviderTest {

    private static final Long ROOM_ID = 1L;
    private static final String ROOM_NO = "FIRE202601130001";
    private static final Long SCHEME_ID = 81L;
    private static final Long VERSION_ID = 101L;

    private final EmgRoomLookup roomLookup = mock(EmgRoomLookup.class);
    private final EmgSchemeMapper schemeMapper = mock(EmgSchemeMapper.class);
    private final EmgSchemeVersionMapper versionMapper = mock(EmgSchemeVersionMapper.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final EmgSchemeReplayBaseProvider provider = new EmgSchemeReplayBaseProvider(roomLookup,
            schemeMapper, versionMapper, objectMapper);

    @Test
    @DisplayName("E804：有版本快照时首帧为 SNAPSHOT 并带图形数组")
    void base_returns_snapshot() {
        when(roomLookup.findRoom(ROOM_NO)).thenReturn(room());
        when(schemeMapper.selectLatestByRoom(ROOM_ID)).thenReturn(scheme());
        EmgSchemeVersion version = new EmgSchemeVersion();
        version.setVersionId(VERSION_ID);
        version.setVersionNo(2);
        version.setSchemeId(SCHEME_ID);
        version.setSnapshotSeq(40L);
        version.setPlotCount(1);
        version.setSnapshotData("{\"plots\":[{\"plotId\":\"p1\",\"plotType\":\"ICON\"}]}");
        when(versionMapper.selectSnapshotForReplay(SCHEME_ID, 42L)).thenReturn(version);

        Map<String, Object> base = provider.base(ROOM_NO, 42L);
        assertThat(base).containsEntry("mode", "SNAPSHOT");
        assertThat(base).containsEntry("schemeId", SCHEME_ID);
        assertThat(base).containsEntry("versionNo", 2);
        assertThat(base).containsEntry("snapshotSeq", 40L);
        assertThat((java.util.List<?>) base.get("plots")).hasSize(1);
    }

    @Test
    @DisplayName("E804：房间没有方案时返回空图（带原因），不返回 null")
    void base_returns_empty_when_no_scheme() {
        when(roomLookup.findRoom(ROOM_NO)).thenReturn(room());
        when(schemeMapper.selectLatestByRoom(ROOM_ID)).thenReturn(null);
        Map<String, Object> base = provider.base(ROOM_NO, 0L);
        assertThat(base).containsEntry("mode", "EMPTY");
        assertThat(base).containsKey("reason");
        assertThat((java.util.List<?>) base.get("plots")).isEmpty();
    }

    @Test
    @DisplayName("E804：房间不存在时返回空图")
    void base_returns_empty_when_room_missing() {
        when(roomLookup.findRoom(ROOM_NO)).thenReturn(null);
        Map<String, Object> base = provider.base(ROOM_NO, 0L);
        assertThat(base).containsEntry("mode", "EMPTY");
        assertThat(base).containsKey("reason");
    }

    @Test
    @DisplayName("E804：方案没有可用快照时返回空图")
    void base_returns_empty_when_snapshot_missing() {
        when(roomLookup.findRoom(ROOM_NO)).thenReturn(room());
        when(schemeMapper.selectLatestByRoom(ROOM_ID)).thenReturn(scheme());
        when(versionMapper.selectSnapshotForReplay(SCHEME_ID, 10L)).thenReturn(null);
        Map<String, Object> base = provider.base(ROOM_NO, 10L);
        assertThat(base).containsEntry("mode", "EMPTY");
        assertThat(base.get("reason")).asString().contains("快照");
    }

    /**
     * 房间。
     *
     * @return 房间
     */
    private EmgRoom room() {
        EmgRoom room = new EmgRoom();
        room.setRoomId(ROOM_ID);
        room.setRoomNo(ROOM_NO);
        return room;
    }

    /**
     * 方案。
     *
     * @return 方案
     */
    private EmgScheme scheme() {
        EmgScheme scheme = new EmgScheme();
        scheme.setSchemeId(SCHEME_ID);
        scheme.setSchemeNo("SCFIRE202601130001");
        scheme.setRoomId(ROOM_ID);
        return scheme;
    }
}
