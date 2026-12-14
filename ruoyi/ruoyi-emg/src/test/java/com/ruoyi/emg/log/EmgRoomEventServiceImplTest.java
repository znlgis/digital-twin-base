package com.ruoyi.emg.log;

import com.ruoyi.emg.collab.EmgRoomBroadcaster;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.collab.EmgRoomSeqService;
import com.ruoyi.emg.domain.dto.EmgEventAppendCmd;
import com.ruoyi.emg.domain.entity.EmgPlotLog;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgMemberStatus;
import com.ruoyi.emg.domain.enums.EmgPlotOpType;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.domain.enums.EmgWsMessageType;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgRoomEventPageVo;
import com.ruoyi.emg.mapper.EmgRoomEventMapper;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 房间事件服务测试。
 *
 * <p>依据：详设 V1.0 §3.5（先落库后广播）、§5.5（留痕即回放）与 §6.10（补拉上限 1000）。
 * 断言：序号与留痕同源、广播携带同一序号、补拉单次上限截断并返回 nextAfterSeq/hasMore、
 * 非成员拒绝补拉。</p>
 *
 * @author 项目实施组
 */
class EmgRoomEventServiceImplTest {

    private static final Long ROOM_ID = 1L;
    private static final String ROOM_NO = "FIRE202601130001";
    private static final Long USER_ID = 10086L;

    private final EmgRoomSeqService seqService = mock(EmgRoomSeqService.class);
    private final EmgRoomEventMapper eventMapper = mock(EmgRoomEventMapper.class);
    private final EmgRoomLookup roomLookup = mock(EmgRoomLookup.class);
    private final EmgRoomBroadcaster broadcaster = mock(EmgRoomBroadcaster.class);
    private final EmgRoomAccessGuard accessGuard = new EmgRoomAccessGuard();

    private final EmgRoomEventServiceImpl service =
            new EmgRoomEventServiceImpl(seqService, eventMapper, roomLookup, accessGuard, broadcaster);

    @Test
    @DisplayName("append：分配序号、写留痕、广播同一序号")
    void append() {
        when(seqService.nextSeq(ROOM_NO, ROOM_ID)).thenReturn(12L);
        long seq = service.append(new EmgEventAppendCmd(ROOM_ID, ROOM_NO, null, EmgPlotOpType.PERM,
                USER_ID, "张三", null, "{\"perm\":\"PLOT\"}", EmgWsMessageType.MEMBER_PERM,
                Map.of("userId", 20001L)));
        assertThat(seq).isEqualTo(12L);

        ArgumentCaptor<EmgPlotLog> captor = ArgumentCaptor.forClass(EmgPlotLog.class);
        verify(eventMapper).insert(captor.capture());
        EmgPlotLog log = captor.getValue();
        assertThat(log.getSeqNo()).isEqualTo(12L);
        assertThat(log.getOpType()).isEqualTo("PERM");
        assertThat(log.getEventType()).isEqualTo("MEMBER_PERM");
        verify(broadcaster).broadcast(eq(ROOM_NO), eq(EmgWsMessageType.MEMBER_PERM), eq(12L),
                eq(String.valueOf(USER_ID)), any());
    }

    @Test
    @DisplayName("append：未指定消息类型时只留痕不广播")
    void append_without_ws_type() {
        when(seqService.nextSeq(ROOM_NO, ROOM_ID)).thenReturn(3L);
        service.append(new EmgEventAppendCmd(ROOM_ID, ROOM_NO, null, EmgPlotOpType.UPDATE,
                USER_ID, "张三", null, null, null, null));
        verify(eventMapper).insert(any(EmgPlotLog.class));
        verify(broadcaster, never()).broadcast(anyString(), any(), anyLong(), anyString(), any());
    }

    @Test
    @DisplayName("补拉：按 seq 升序、nextAfterSeq 取末条、hasMore 由多取一条判断")
    void pull() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room());
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member());
        when(eventMapper.selectAfterSeq(eq(ROOM_ID), eq(0L), eq(3))).thenReturn(List.of(
                log(1L, "CREATE", "PLOT_ADD"),
                log(2L, "UPDATE", "PLOT_UPDATE"),
                log(3L, "DELETE", "PLOT_DELETE")));
        when(seqService.currentMaxSeq(ROOM_ID)).thenReturn(3L);

        EmgRoomEventPageVo page = service.pull(ROOM_NO, 0L, 2, USER_ID);
        assertThat(page.events()).hasSize(2);
        assertThat(page.events()).extracting(e -> e.getSeq()).containsExactly(1L, 2L);
        assertThat(page.events()).extracting(e -> e.getType())
                .containsExactly("PLOT_ADD", "PLOT_UPDATE");
        assertThat(page.nextAfterSeq()).isEqualTo(2L);
        assertThat(page.maxSeq()).isEqualTo(3L);
        assertThat(page.hasMore()).isTrue();
    }

    @Test
    @DisplayName("补拉：limit 超过 1000 时按 1000 截断")
    void pull_limit_capped() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room());
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member());
        when(eventMapper.selectAfterSeq(eq(ROOM_ID), eq(0L), eq(1001))).thenReturn(List.of());
        when(seqService.currentMaxSeq(ROOM_ID)).thenReturn(0L);
        service.pull(ROOM_NO, 0L, 5000, USER_ID);
        verify(eventMapper).selectAfterSeq(ROOM_ID, 0L, 1001);
    }

    @Test
    @DisplayName("补拉：非成员拒绝 6007")
    void pull_requires_membership() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room());
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(null);
        assertThatThrownBy(() -> service.pull(ROOM_NO, 0L, 100, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.NOT_ROOM_MEMBER);
        verify(eventMapper, never()).selectAfterSeq(anyLong(), anyLong(), any(Integer.class));
    }

    /**
     * 房间桩。
     *
     * @return 房间
     */
    private EmgRoom room() {
        EmgRoom room = new EmgRoom();
        room.setRoomId(ROOM_ID);
        room.setRoomNo(ROOM_NO);
        room.setOwnerId(1L);
        room.setStatus(EmgRoomStatus.OPEN.name());
        room.setExpireAt(OffsetDateTime.now().plusHours(24));
        return room;
    }

    /**
     * 成员桩。
     *
     * @return 成员
     */
    private EmgRoomMember member() {
        EmgRoomMember member = new EmgRoomMember();
        member.setRoomId(ROOM_ID);
        member.setUserId(USER_ID);
        member.setPerm("EDIT");
        member.setStatus(EmgMemberStatus.ACTIVE.name());
        return member;
    }

    /**
     * 留痕桩。
     *
     * @param seq    序号
     * @param opType 操作类型
     * @param eventType 消息类型
     * @return 留痕
     */
    private EmgPlotLog log(long seq, String opType, String eventType) {
        EmgPlotLog log = new EmgPlotLog();
        log.setLogId(seq);
        log.setRoomId(ROOM_ID);
        log.setSeqNo(seq);
        log.setOpType(opType);
        log.setEventType(eventType);
        log.setOperatorId(USER_ID);
        log.setOperatorName("张三");
        log.setOpTime(OffsetDateTime.now());
        return log;
    }
}
