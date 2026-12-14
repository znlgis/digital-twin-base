package com.ruoyi.emg.plot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.collab.EmgRoomSeqService;
import com.ruoyi.emg.domain.entity.EmgPlotLog;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgMemberStatus;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgPlotExportVo;
import com.ruoyi.emg.domain.vo.EmgPlotLogPageVo;
import com.ruoyi.emg.domain.vo.EmgPlotLogStatVo;
import com.ruoyi.emg.domain.vo.EmgPlotReplayVo;
import com.ruoyi.emg.log.EmgRoomEventService;
import com.ruoyi.emg.mapper.EmgRoomEventMapper;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import com.ruoyi.emg.service.spi.EmgTaskSpiAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 留痕与回放服务测试（E801—E806）。
 *
 * <p>依据：详设 V1.0 §6.9 表 6-17、§8.5 表 8-6、§4.5 表 4-7 与业务方案表 5-5。</p>
 *
 * <p>覆盖：分页筛选口径（人/类型/时间，最新在前）、单条详情的快照解析、
 * 回放序号区间与上界、越界 6030、回放底图（快照提供者缺失/异常时降级为空图）、
 * 导出经 SPI-09、统计分组标签。</p>
 *
 * @author 项目实施组
 */
class EmgPlotLogServiceImplTest {

    private static final Long ROOM_ID = 1L;
    private static final String ROOM_NO = "FIRE202601130001";
    private static final Long USER_ID = 10086L;

    private final EmgRoomLookup roomLookup = mock(EmgRoomLookup.class);
    private final EmgRoomAccessGuard accessGuard = new EmgRoomAccessGuard();
    private final EmgRoomEventService eventService = mock(EmgRoomEventService.class);
    private final EmgRoomEventMapper eventMapper = mock(EmgRoomEventMapper.class);
    private final EmgRoomSeqService seqService = mock(EmgRoomSeqService.class);
    private final EmgTaskSpiAdapter taskAdapter = mock(EmgTaskSpiAdapter.class);
    private final ObjectProvider<EmgReplayBaseProvider> baseProvider = mock(ObjectProvider.class);
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final EmgPlotLogServiceImpl service = new EmgPlotLogServiceImpl(roomLookup, accessGuard,
            eventService, eventMapper, seqService, taskAdapter, objectMapper, baseProvider, "EMG_PLOT_LOG_EXPORT");

    {
        when(baseProvider.getIfAvailable()).thenReturn(null);
    }

    @Test
    @DisplayName("E801 分页：按人/类型/时间筛选，最新在前并返回总数")
    void page_with_filters() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room());
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member());
        OffsetDateTime begin = OffsetDateTime.parse("2026-01-01T00:00:00+08:00");
        OffsetDateTime end = OffsetDateTime.parse("2026-01-02T00:00:00+08:00");
        when(eventMapper.selectLogPage(eq(ROOM_ID), eq(20001L), eq("MOVE"), eq(begin), eq(end), eq(20), eq(20)))
                .thenReturn(List.of(log(30, "MOVE"), log(20, "MOVE")));
        when(eventMapper.countLogPage(eq(ROOM_ID), eq(20001L), eq("MOVE"), eq(begin), eq(end))).thenReturn(22L);

        EmgPlotLogPageVo page = service.page(ROOM_NO, 20001L, "move", begin, end, 2, 20, USER_ID);

        assertThat(page.total()).isEqualTo(22L);
        assertThat(page.rows()).extracting(r -> r.seqNo()).containsExactly(30L, 20L);
        assertThat(page.rows().get(0).opType()).isEqualTo("MOVE");
    }

    @Test
    @DisplayName("E801 参数非法：分页越界 6103、时间范围倒置 6109、操作类型非法 6103")
    void page_validation() {
        assertThatThrownBy(() -> service.page(ROOM_NO, null, null, null, null, 0, 20, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_PAGE_INVALID);
        assertThatThrownBy(() -> service.page(ROOM_NO, null, null, null, null, 1, 201, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_PAGE_INVALID);
        OffsetDateTime begin = OffsetDateTime.parse("2026-01-02T00:00:00+08:00");
        OffsetDateTime end = OffsetDateTime.parse("2026-01-01T00:00:00+08:00");
        assertThatThrownBy(() -> service.page(ROOM_NO, null, null, begin, end, 1, 20, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_TIME_RANGE_INVALID);
        assertThatThrownBy(() -> service.page(ROOM_NO, null, "UNKNOWN", null, null, 1, 20, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_PAGE_INVALID);
    }

    @Test
    @DisplayName("E803 详情：不存在返回 6114，存在时解析前后快照")
    void detail() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room());
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member());
        when(eventMapper.selectByLogId(ROOM_ID, 7L)).thenReturn(null);
        assertThatThrownBy(() -> service.detail(ROOM_NO, 7L, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.DATA_NOT_VISIBLE);

        EmgPlotLog row = log(7, "UPDATE");
        row.setBeforeSnapshot("{\"style\":{}}");
        row.setAfterSnapshot("{\"style\":{\"fill\":\"#fff\"}}");
        when(eventMapper.selectByLogId(ROOM_ID, 7L)).thenReturn(row);
        var detail = service.detail(ROOM_NO, 7L, USER_ID);
        assertThat(detail.before().path("style").isObject()).isTrue();
        assertThat(detail.after().path("style").path("fill").asText()).isEqualTo("#fff");
    }

    @Test
    @DisplayName("E804 回放：带 afterSeq/maxSeq 上界，多取一条判断 hasMore，底图降级为空图")
    void replay() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room());
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member());
        when(seqService.currentMaxSeq(ROOM_ID)).thenReturn(10L);
        when(eventMapper.selectSeqRange(eq(ROOM_ID), eq(3L), eq(5L), eq(3)))
                .thenReturn(List.of(log(4, "CREATE"), log(5, "UPDATE")));

        EmgPlotReplayVo replay = service.replay(ROOM_NO, 3L, 5L, 2, USER_ID);

        assertThat(replay.events()).extracting(e -> e.getSeq()).containsExactly(4L, 5L);
        assertThat(replay.nextAfterSeq()).isEqualTo(5L);
        assertThat(replay.maxSeq()).isEqualTo(5L);
        assertThat(replay.hasMore()).isFalse();
        assertThat(replay.base()).containsEntry("mode", "EMPTY");
    }

    @Test
    @DisplayName("E804 序号越界返回 6030；maxSeq 小于 afterSeq 返回 6103；pageSize 超限 6103")
    void replay_validation() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room());
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member());
        when(seqService.currentMaxSeq(ROOM_ID)).thenReturn(10L);

        assertThatThrownBy(() -> service.replay(ROOM_NO, 11L, null, null, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.REPLAY_SEQ_OUT_OF_RANGE);
        assertThatThrownBy(() -> service.replay(ROOM_NO, 1L, 999L, null, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.REPLAY_SEQ_OUT_OF_RANGE);
        assertThatThrownBy(() -> service.replay(ROOM_NO, 5L, 3L, null, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_PAGE_INVALID);
        assertThatThrownBy(() -> service.replay(ROOM_NO, 0L, 5L, 501, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_PAGE_INVALID);
    }

    @Test
    @DisplayName("E804 快照提供者可用时返回其底图；异常时降级为空图")
    void replay_base_provider() {
        EmgReplayBaseProvider provider = mock(EmgReplayBaseProvider.class);
        when(baseProvider.getIfAvailable()).thenReturn(provider);
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room());
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member());
        when(seqService.currentMaxSeq(ROOM_ID)).thenReturn(10L);
        when(eventMapper.selectSeqRange(eq(ROOM_ID), eq(0L), eq(10L), eq(501))).thenReturn(List.of());
        when(provider.base(ROOM_NO, 0L)).thenReturn(Map.of("mode", "SNAPSHOT", "versionNo", 3));

        assertThat(service.replay(ROOM_NO, 0L, null, null, USER_ID).base())
                .containsEntry("mode", "SNAPSHOT").containsEntry("versionNo", 3);

        when(provider.base(ROOM_NO, 0L)).thenThrow(new IllegalStateException("snapshot down"));
        assertThat(service.replay(ROOM_NO, 0L, null, null, USER_ID).base())
                .containsEntry("mode", "EMPTY");
    }

    @Test
    @DisplayName("E802 时间轴复用补拉实现")
    void timeline_delegates() {
        var page = new com.ruoyi.emg.domain.vo.EmgRoomEventPageVo(List.of(), 0L, 0L, false);
        when(eventService.pull(ROOM_NO, 5L, 100, USER_ID)).thenReturn(page);
        assertThat(service.timeline(ROOM_NO, 5L, 100, USER_ID)).isSameAs(page);
    }

    @Test
    @DisplayName("E805 导出经 SPI-09 返回任务号；平台返回空时 6032")
    void export() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room());
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member());
        when(taskAdapter.submit(any())).thenReturn(9L);
        EmgPlotExportVo vo = service.export(ROOM_NO, 20001L, "move", null, null, USER_ID);
        assertThat(vo.taskId()).isEqualTo("9");

        when(taskAdapter.submit(any())).thenReturn(null);
        assertThatThrownBy(() -> service.export(ROOM_NO, null, null, null, null, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLATFORM_UNAVAILABLE);
    }

    @Test
    @DisplayName("E806 统计：总条数、序号区间与按类型/按人分组（中文标签）")
    void stat() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room());
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member());
        when(eventMapper.selectLogStat(eq(ROOM_ID), eq(null), eq(null)))
                .thenReturn(Map.of("total", 12L, "minSeq", 1L, "maxSeq", 12L));
        when(eventMapper.selectStatByOpType(eq(ROOM_ID), eq(null), eq(null)))
                .thenReturn(List.of(Map.of("opType", "MOVE", "cnt", 7L),
                        Map.of("opType", "CREATE", "cnt", 5L)));
        when(eventMapper.selectStatByOperator(eq(ROOM_ID), eq(null), eq(null)))
                .thenReturn(List.of(Map.of("operatorId", 20001L, "operatorName", "李四", "cnt", 12L)));

        EmgPlotLogStatVo stat = service.stat(ROOM_NO, null, null, USER_ID);

        assertThat(stat.total()).isEqualTo(12L);
        assertThat(stat.minSeq()).isEqualTo(1L);
        assertThat(stat.maxSeq()).isEqualTo(12L);
        assertThat(stat.byOpType()).extracting(i -> i.key()).containsExactly("MOVE", "CREATE");
        assertThat(stat.byOpType()).extracting(i -> i.label()).containsExactly("移动", "新增");
        assertThat(stat.byOperator()).extracting(i -> i.label()).containsExactly("李四");
    }

    @Test
    @DisplayName("非成员拒绝访问留痕：6007")
    void requires_membership() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room());
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(null);
        assertThatThrownBy(() -> service.detail(ROOM_NO, 1L, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.NOT_ROOM_MEMBER);
        verify(eventMapper, never()).selectByLogId(anyLong(), anyLong());
    }

    private EmgRoom room() {
        EmgRoom room = new EmgRoom();
        room.setRoomId(ROOM_ID);
        room.setRoomNo(ROOM_NO);
        room.setOwnerId(1L);
        room.setStatus(EmgRoomStatus.OPEN.name());
        room.setExpireAt(OffsetDateTime.now().plusHours(24));
        return room;
    }

    private EmgRoomMember member() {
        EmgRoomMember member = new EmgRoomMember();
        member.setRoomId(ROOM_ID);
        member.setUserId(USER_ID);
        member.setDeptId(10L);
        member.setPerm("VIEW");
        member.setStatus(EmgMemberStatus.ACTIVE.name());
        return member;
    }

    private EmgPlotLog log(long seq, String opType) {
        EmgPlotLog log = new EmgPlotLog();
        log.setLogId(seq);
        log.setRoomId(ROOM_ID);
        log.setSeqNo(seq);
        log.setOpType(opType);
        log.setEventType("MOVE".equals(opType) ? "PLOT_UPDATE" : "PLOT_ADD");
        log.setOperatorId(20001L);
        log.setOperatorName("李四");
        log.setOpTime(OffsetDateTime.now());
        return log;
    }
}
