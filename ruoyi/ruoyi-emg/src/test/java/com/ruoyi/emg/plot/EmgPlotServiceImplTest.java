package com.ruoyi.emg.plot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.domain.dto.EmgEventAppendCmd;
import com.ruoyi.emg.domain.dto.EmgPlotBatchPermDto;
import com.ruoyi.emg.domain.dto.EmgPlotCreateDto;
import com.ruoyi.emg.domain.dto.EmgPlotLockDto;
import com.ruoyi.emg.domain.dto.EmgPlotPermDto;
import com.ruoyi.emg.domain.dto.EmgPlotUpdateDto;
import com.ruoyi.emg.domain.dto.EmgPlotVisibleDto;
import com.ruoyi.emg.domain.dto.EmgPlotZindexDto;
import com.ruoyi.emg.domain.entity.EmgPlot;
import com.ruoyi.emg.domain.entity.EmgPlotPerm;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgMemberStatus;
import com.ruoyi.emg.domain.enums.EmgPlotOpType;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.domain.enums.EmgWsMessageType;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgPlotImportVo;
import com.ruoyi.emg.domain.vo.EmgPlotPageVo;
import com.ruoyi.emg.domain.vo.EmgPlotWriteVo;
import com.ruoyi.emg.log.EmgRoomEventService;
import com.ruoyi.emg.mapper.EmgPlotMapper;
import com.ruoyi.emg.mapper.EmgPlotPermMapper;
import com.ruoyi.emg.mapper.EmgRoomMemberMapper;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import com.ruoyi.emg.service.spi.EmgTaskSpiAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.lang.reflect.Method;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 标绘服务测试。
 *
 * <p>依据：详设 V1.0 §6.5 表 6-8/6-9/6-10、§8.4 表 8-4/8-5、§5.5 表 5-6/5-7，
 * 业务方案 §5.4/§5.5 与 ACB-05/06/07/08/14。</p>
 *
 * <p>覆盖任务书要求的五类断言：<b>6013 版本冲突（异常 data 带最新图形）</b>、
 * <b>6012 图形锁</b>、<b>批量上限</b>、<b>留痕与写操作同事务</b>（注解 + 异常传播）、
 * <b>键集分页游标</b>；另外覆盖 6104 重复提交、6015 类型、6115 几何、6014 数量上限、
 * 6116 撤销不存在、6008 席位权限、ACB-05 的 5 类留痕操作与 ACB-06 的显隐不落库。</p>
 *
 * <p><b>为什么手工装配而不是 Spring 容器</b>：用例验证的是业务分支与错误码，
 * 手工装配让依赖关系一目了然，也避免被数据源、MyBatis 与 Redis 的可用性绑架——
 * 这些在 CI 上都没有。</p>
 *
 * @author 项目实施组
 */
class EmgPlotServiceImplTest {

    private static final Long ROOM_ID = 1L;
    private static final String ROOM_NO = "FIRE202601130001";
    private static final Long USER_ID = 10086L;
    private static final Long OTHER_ID = 20001L;
    private static final UUID PLOT_ID = UUID.fromString("6f1c2a90-3b7d-4c55-9e21-000000000001");

    private final EmgPlotMapper plotMapper = mock(EmgPlotMapper.class);
    private final EmgPlotPermMapper permMapper = mock(EmgPlotPermMapper.class);
    private final EmgRoomLookup roomLookup = mock(EmgRoomLookup.class);
    private final EmgRoomEventService eventService = mock(EmgRoomEventService.class);
    private final EmgRoomMemberMapper memberMapper = mock(EmgRoomMemberMapper.class);
    private final EmgPlotImportChunkWriter importWriter = mock(EmgPlotImportChunkWriter.class);
    private final EmgTaskSpiAdapter taskAdapter = mock(EmgTaskSpiAdapter.class);
    private final ObjectProvider<EmgPlotCardResolver> cardProvider = mock(ObjectProvider.class);
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final EmgRoomAccessGuard accessGuard = new EmgRoomAccessGuard();
    private final EmgPlotGeoJsonValidator geoValidator = new EmgPlotGeoJsonValidator(objectMapper);
    private final EmgPlotPermEvaluator permEvaluator = new EmgPlotPermEvaluator();
    private final EmgPlotAudienceResolver audienceResolver = new EmgPlotAudienceResolver(memberMapper);
    private final EmgPlotImportParser importParser = new EmgPlotImportParser(objectMapper);

    private final EmgPlotServiceImpl service = new EmgPlotServiceImpl(plotMapper, permMapper, roomLookup,
            accessGuard, eventService, geoValidator, permEvaluator, audienceResolver, importParser,
            importWriter, taskAdapter, objectMapper, cardProvider, 5000, 5 * 1024 * 1024L, "EMG_PLOT_EXPORT");

    {
        when(cardProvider.getIfAvailable()).thenReturn(null);
        when(eventService.append(any())).thenReturn(11L);
    }

    @Test
    @DisplayName("E302 新增：写入图形、留痕快照与 PLOT_ADD 同源序号")
    void create_success() throws Exception {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        when(plotMapper.countActiveByRoom(ROOM_ID)).thenReturn(0L);
        when(plotMapper.selectExistingPlotIds(eq(ROOM_ID), anyList())).thenReturn(List.of());
        when(plotMapper.insert(any(EmgPlot.class))).thenReturn(1);

        EmgPlotWriteVo vo = service.create(ROOM_NO, iconCreate(PLOT_ID), USER_ID, "张三");

        assertThat(vo.plotId()).isEqualTo(PLOT_ID);
        assertThat(vo.versionNo()).isEqualTo(1);
        assertThat(vo.seq()).isEqualTo(11L);
        ArgumentCaptor<EmgEventAppendCmd> captor = ArgumentCaptor.forClass(EmgEventAppendCmd.class);
        verify(eventService).append(captor.capture());
        EmgEventAppendCmd cmd = captor.getValue();
        assertThat(cmd.opType()).isEqualTo(EmgPlotOpType.CREATE);
        assertThat(cmd.wsType()).isEqualTo(EmgWsMessageType.PLOT_ADD);
        assertThat(cmd.afterJson()).contains("\"plotId\"");
        assertThat(cmd.payload()).containsKey("plot");
        // PUBLIC 图形受众为 null（全员），不触发成员列表查询
        assertThat(cmd.audience()).isNull();
        verify(memberMapper, never()).selectActiveByRoom(anyLong());
    }

    @Test
    @DisplayName("E302 重复 plotId 返回 6104，且不再插入")
    void create_duplicate() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        when(plotMapper.countActiveByRoom(ROOM_ID)).thenReturn(0L);
        when(plotMapper.selectExistingPlotIds(eq(ROOM_ID), anyList())).thenReturn(List.of(PLOT_ID));

        assertThatThrownBy(() -> service.create(ROOM_NO, iconCreate(PLOT_ID), USER_ID, "张三"))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_DUPLICATE);
        verify(plotMapper, never()).insert(any());
    }

    @Test
    @DisplayName("E302 类型不支持返回 6015，几何非法返回 6115")
    void create_validation() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));

        assertThatThrownBy(() -> service.create(ROOM_NO,
                new EmgPlotCreateDto(PLOT_ID, "CIRCLE", point(), null, null, null, null, null, null),
                USER_ID, "张三"))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLOT_TYPE_UNSUPPORTED);

        assertThatThrownBy(() -> service.create(ROOM_NO,
                new EmgPlotCreateDto(PLOT_ID, "AREA", point(), null, null, null, null, null, null),
                USER_ID, "张三"))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLOT_GEOMETRY_INVALID);
    }

    @Test
    @DisplayName("E302 单房间 5000 上限返回 6014")
    void create_limit() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        when(plotMapper.countActiveByRoom(ROOM_ID)).thenReturn(5000L);

        assertThatThrownBy(() -> service.create(ROOM_NO, iconCreate(PLOT_ID), USER_ID, "张三"))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLOT_LIMIT_EXCEEDED);
    }

    @Test
    @DisplayName("E303 版本冲突返回 6013，且异常 data 带库内最新图形")
    void update_version_conflict() {
        EmgPlot current = plot(PLOT_ID, 3, false, "PUBLIC");
        current.setCreatedBy(OTHER_ID);
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        when(plotMapper.selectByRoomAndPlot(ROOM_ID, PLOT_ID)).thenReturn(current);
        when(permMapper.selectByPlotId(PLOT_ID)).thenReturn(List.of());

        EmgBizException ex = catchThrowableOfType(() -> service.update(ROOM_NO, PLOT_ID,
                new EmgPlotUpdateDto(2, null, null, Map.of("fill", "#fff"), null, null, "PUBLIC", null),
                USER_ID, "张三"), EmgBizException.class);
        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(EmgErrorCode.PLOT_VERSION_CONFLICT);
        assertThat(ex.getData()).containsKey("plot");
        @SuppressWarnings("unchecked")
        Map<String, Object> latest = (Map<String, Object>) ex.getData().get("plot");
        assertThat(latest).containsEntry("plotId", PLOT_ID.toString())
                .containsEntry("versionNo", 3);
        verify(plotMapper, never()).updateContentSelective(any(), anyInt());
        verify(eventService, never()).append(any());
    }

    @Test
    @DisplayName("E303 修改成功：版本 +1、留痕 UPDATE、PLOT_UPDATE 载荷含 patch 与 versionNo")
    void update_success() {
        EmgPlot current = plot(PLOT_ID, 3, false, "PUBLIC");
        current.setCreatedBy(OTHER_ID);
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        when(plotMapper.selectByRoomAndPlot(ROOM_ID, PLOT_ID)).thenReturn(current);
        when(permMapper.selectByPlotId(PLOT_ID)).thenReturn(List.of());
        when(plotMapper.updateContentSelective(any(), eq(3))).thenReturn(1);

        EmgPlotWriteVo vo = service.update(ROOM_NO, PLOT_ID,
                new EmgPlotUpdateDto(3, null, null, Map.of("fill", "#fff"), null, null, "PUBLIC", null),
                USER_ID, "张三");

        assertThat(vo.versionNo()).isEqualTo(4);
        ArgumentCaptor<EmgEventAppendCmd> captor = ArgumentCaptor.forClass(EmgEventAppendCmd.class);
        verify(eventService).append(captor.capture());
        EmgEventAppendCmd cmd = captor.getValue();
        assertThat(cmd.opType()).isEqualTo(EmgPlotOpType.UPDATE);
        assertThat(cmd.wsType()).isEqualTo(EmgWsMessageType.PLOT_UPDATE);
        assertThat(cmd.payload()).containsEntry("versionNo", 4);
        assertThat(cmd.beforeJson()).contains("style");
    }

    @Test
    @DisplayName("E303/E304 图形被他人锁定返回 6012；房主可越过锁定")
    void locked_requires_authorized_seat() {
        EmgPlot locked = plot(PLOT_ID, 1, true, "PUBLIC");
        locked.setCreatedBy(OTHER_ID);
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        when(plotMapper.selectByRoomAndPlot(ROOM_ID, PLOT_ID)).thenReturn(locked);
        when(permMapper.selectByPlotId(PLOT_ID)).thenReturn(List.of());

        assertThatThrownBy(() -> service.update(ROOM_NO, PLOT_ID,
                new EmgPlotUpdateDto(1, null, null, Map.of("fill", "#fff"), null, null, "PUBLIC", null),
                USER_ID, "张三"))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLOT_LOCKED);

        // 房主（ownerId == 当前用户）可以解锁：否则误锁会把房间卡死
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, USER_ID));
        when(plotMapper.updateContentSelective(any(), eq(1))).thenReturn(1);
        EmgPlotWriteVo vo = service.update(ROOM_NO, PLOT_ID,
                new EmgPlotUpdateDto(1, null, null, Map.of("fill", "#fff"), null, null, "PUBLIC", null),
                USER_ID, "张三");
        assertThat(vo.versionNo()).isEqualTo(2);
    }

    @Test
    @DisplayName("席位只读（VIEW）时写标绘返回 6008")
    void write_requires_plot_perm() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("VIEW"));

        assertThatThrownBy(() -> service.create(ROOM_NO, iconCreate(PLOT_ID), USER_ID, "张三"))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PERMISSION_DENIED);
    }

    @Test
    @DisplayName("E304 删除要求 EDIT 席位：PLOT 席位返回 6008，EDIT 席位写入 DELETE 留痕")
    void delete_requires_edit() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("PLOT"));
        assertThatThrownBy(() -> service.delete(ROOM_NO, PLOT_ID, USER_ID, "张三"))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PERMISSION_DENIED);

        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        EmgPlot current = plot(PLOT_ID, 1, false, "PUBLIC");
        current.setCreatedBy(OTHER_ID);
        when(plotMapper.selectByRoomAndPlot(ROOM_ID, PLOT_ID)).thenReturn(current);
        when(permMapper.selectByPlotId(PLOT_ID)).thenReturn(List.of());
        when(plotMapper.markDeleted(ROOM_ID, PLOT_ID)).thenReturn(1);

        assertThat(service.delete(ROOM_NO, PLOT_ID, USER_ID, "张三")).isEqualTo(11L);
        verify(permMapper).deleteByPlotId(PLOT_ID);
        ArgumentCaptor<EmgEventAppendCmd> captor = ArgumentCaptor.forClass(EmgEventAppendCmd.class);
        verify(eventService).append(captor.capture());
        assertThat(captor.getValue().opType()).isEqualTo(EmgPlotOpType.DELETE);
        assertThat(captor.getValue().wsType()).isEqualTo(EmgWsMessageType.PLOT_DELETE);
        assertThat(captor.getValue().beforeJson()).contains("geom");
    }

    @Test
    @DisplayName("ACB-06 显隐：只写 HIDE 留痕并广播，不写 emg_plot（锁定也可隐藏）")
    void visible_does_not_touch_plot_table() {
        EmgPlot locked = plot(PLOT_ID, 1, true, "PUBLIC");
        locked.setCreatedBy(OTHER_ID);
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("PLOT"));
        when(plotMapper.selectByRoomAndPlot(ROOM_ID, PLOT_ID)).thenReturn(locked);
        when(permMapper.selectByPlotId(PLOT_ID)).thenReturn(List.of());

        var vo = service.setVisible(ROOM_NO, PLOT_ID, new EmgPlotVisibleDto(false), USER_ID, "张三");

        assertThat(vo.visible()).isFalse();
        ArgumentCaptor<EmgEventAppendCmd> captor = ArgumentCaptor.forClass(EmgEventAppendCmd.class);
        verify(eventService).append(captor.capture());
        EmgEventAppendCmd cmd = captor.getValue();
        assertThat(cmd.opType()).isEqualTo(EmgPlotOpType.HIDE);
        assertThat(cmd.wsType()).isEqualTo(EmgWsMessageType.PLOT_VISIBLE);
        assertThat(cmd.payload()).containsEntry("visible", false).containsEntry("userId", USER_ID);
        verify(plotMapper, never()).updateLocked(anyLong(), any(), any(Boolean.class));
        verify(plotMapper, never()).updateContentSelective(any(), anyInt());
    }

    @Test
    @DisplayName("ACB-07 锁定：写 emg_plot.locked 并广播 PLOT_LOCK")
    void lock_writes_and_broadcasts() {
        EmgPlot unlocked = plot(PLOT_ID, 1, false, "PUBLIC");
        unlocked.setCreatedBy(USER_ID);
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("PLOT"));
        when(plotMapper.selectByRoomAndPlot(ROOM_ID, PLOT_ID)).thenReturn(unlocked);
        when(permMapper.selectByPlotId(PLOT_ID)).thenReturn(List.of());
        when(plotMapper.updateLocked(ROOM_ID, PLOT_ID, true)).thenReturn(1);

        var vo = service.setLocked(ROOM_NO, PLOT_ID, new EmgPlotLockDto(true), USER_ID, "张三");

        assertThat(vo.locked()).isTrue();
        verify(plotMapper).updateLocked(ROOM_ID, PLOT_ID, true);
        ArgumentCaptor<EmgEventAppendCmd> captor = ArgumentCaptor.forClass(EmgEventAppendCmd.class);
        verify(eventService).append(captor.capture());
        assertThat(captor.getValue().opType()).isEqualTo(EmgPlotOpType.LOCK);
        assertThat(captor.getValue().wsType()).isEqualTo(EmgWsMessageType.PLOT_LOCK);
        assertThat(captor.getValue().payload()).containsEntry("locked", true);
    }

    @Test
    @DisplayName("E307 层级批量上限 200：超限返回 6018 且不写库")
    void reorder_batch_limit() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        List<EmgPlotZindexDto.EmgPlotZindexItem> items = new java.util.ArrayList<>();
        for (int i = 0; i < 201; i++) {
            items.add(new EmgPlotZindexDto.EmgPlotZindexItem(UUID.randomUUID(), i));
        }
        assertThatThrownBy(() -> service.reorder(ROOM_NO, new EmgPlotZindexDto(items), USER_ID, "张三"))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.VALUE_OUT_OF_RANGE);
        verify(plotMapper, never()).updateZindex(anyLong(), any(), anyInt());
    }

    @Test
    @DisplayName("E307 层级调整：逐条更新并只写一条 ZINDEX 留痕与 PLOT_ZINDEX 广播")
    void reorder_batch_success() {
        EmgPlot first = plot(PLOT_ID, 1, false, "PUBLIC");
        EmgPlot second = plot(UUID.randomUUID(), 1, false, "PUBLIC");
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        when(plotMapper.selectByRoomAndPlots(eq(ROOM_ID), anyList())).thenReturn(List.of(first, second));
        when(permMapper.selectByPlotIds(anyList())).thenReturn(List.of());

        var vo = service.reorder(ROOM_NO, new EmgPlotZindexDto(List.of(
                new EmgPlotZindexDto.EmgPlotZindexItem(first.getPlotId(), 300),
                new EmgPlotZindexDto.EmgPlotZindexItem(second.getPlotId(), 200))), USER_ID, "张三");

        assertThat(vo.items()).hasSize(2);
        verify(plotMapper, times(2)).updateZindex(anyLong(), any(), anyInt());
        ArgumentCaptor<EmgEventAppendCmd> captor = ArgumentCaptor.forClass(EmgEventAppendCmd.class);
        verify(eventService).append(captor.capture());
        assertThat(captor.getValue().opType()).isEqualTo(EmgPlotOpType.ZINDEX);
        assertThat(captor.getValue().wsType()).isEqualTo(EmgWsMessageType.PLOT_ZINDEX);
        assertThat(captor.getValue().payload()).containsKey("items");
    }

    @Test
    @DisplayName("E308 撤销不存在的授权返回 6116；授权写入成功并广播 PLOT_UPDATE")
    void set_perm_revoke_and_grant() {
        EmgPlot current = plot(PLOT_ID, 2, false, "CUSTOM");
        current.setCreatedBy(USER_ID);
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        when(plotMapper.selectByRoomAndPlot(ROOM_ID, PLOT_ID)).thenReturn(current);
        when(permMapper.deleteTarget(PLOT_ID, "USER", OTHER_ID)).thenReturn(0);
        when(permMapper.selectByPlotId(PLOT_ID)).thenReturn(List.of());

        assertThatThrownBy(() -> service.setPerm(ROOM_NO, PLOT_ID,
                new EmgPlotPermDto(List.of(new EmgPlotPermDto.EmgPlotPermItem("USER", OTHER_ID, null))),
                USER_ID, "张三"))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.GRANT_NOT_FOUND);

        EmgPlotPerm grant = new EmgPlotPerm();
        grant.setPlotId(PLOT_ID);
        grant.setTargetType("USER");
        grant.setTargetId(OTHER_ID);
        grant.setPerm("VIEW");
        when(permMapper.upsert(any(EmgPlotPerm.class))).thenReturn(1);
        when(permMapper.selectByPlotId(PLOT_ID)).thenReturn(List.of(grant));

        var vo = service.setPerm(ROOM_NO, PLOT_ID,
                new EmgPlotPermDto(List.of(new EmgPlotPermDto.EmgPlotPermItem("USER", OTHER_ID, "VIEW"))),
                USER_ID, "张三");
        assertThat(vo.perms()).hasSize(1);
        ArgumentCaptor<EmgEventAppendCmd> captor = ArgumentCaptor.forClass(EmgEventAppendCmd.class);
        verify(eventService).append(captor.capture());
        assertThat(captor.getValue().opType()).isEqualTo(EmgPlotOpType.PERM);
        assertThat(captor.getValue().wsType()).isEqualTo(EmgWsMessageType.PLOT_UPDATE);
        assertThat(captor.getValue().payload()).containsKey("patch");
    }

    @Test
    @DisplayName("E309 批量授权上限 500：超限返回 6018；50 条批量授权成功且只广播一次")
    void batch_perm_limit_and_success() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        List<UUID> tooMany = new java.util.ArrayList<>();
        for (int i = 0; i < 501; i++) {
            tooMany.add(UUID.randomUUID());
        }
        assertThatThrownBy(() -> service.batchPerm(ROOM_NO,
                new EmgPlotBatchPermDto(tooMany,
                        List.of(new EmgPlotPermDto.EmgPlotPermItem("DEPT", 20L, "VIEW"))),
                USER_ID, "张三"))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.VALUE_OUT_OF_RANGE);

        List<EmgPlot> plots = new java.util.ArrayList<>();
        List<UUID> plotIds = new java.util.ArrayList<>();
        for (int i = 0; i < 50; i++) {
            UUID id = UUID.randomUUID();
            EmgPlot plot = plot(id, 1, false, "CUSTOM");
            plot.setCreatedBy(USER_ID);
            plots.add(plot);
            plotIds.add(id);
        }
        when(plotMapper.selectByRoomAndPlots(eq(ROOM_ID), anyList())).thenReturn(plots);
        when(permMapper.selectByPlotIds(anyList())).thenReturn(List.of());
        when(permMapper.upsert(any(EmgPlotPerm.class))).thenReturn(1);

        var vo = service.batchPerm(ROOM_NO, new EmgPlotBatchPermDto(plotIds,
                List.of(new EmgPlotPermDto.EmgPlotPermItem("DEPT", 20L, "VIEW"))), USER_ID, "张三");

        assertThat(vo.affected()).isEqualTo(50);
        assertThat(vo.seq()).isEqualTo(11L);
        verify(eventService, times(1)).append(any());
        verify(permMapper, times(50)).upsert(any(EmgPlotPerm.class));
    }

    @Test
    @DisplayName("E301 键集分页：多取一条判断 hasMore，nextCursor 取本页最后一行")
    void page_keyset_cursor() {
        EmgPlot first = plot(UUID.fromString("00000000-0000-0000-0000-000000000001"), 1, false, "PUBLIC");
        first.setZindex(100);
        EmgPlot second = plot(UUID.fromString("00000000-0000-0000-0000-000000000002"), 1, false, "PUBLIC");
        second.setZindex(101);
        EmgPlot third = plot(UUID.fromString("00000000-0000-0000-0000-000000000003"), 1, false, "PUBLIC");
        third.setZindex(102);
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("VIEW"));
        when(plotMapper.selectKeysetPage(eq(ROOM_ID), isNull(), isNull(), isNull(), eq(USER_ID),
                eq(10L), eq(false), eq(3))).thenReturn(List.of(first, second, third));

        EmgPlotPageVo page = service.page(ROOM_NO, null, null, null, 2, USER_ID);

        assertThat(page.rows()).hasSize(2);
        assertThat(page.hasMore()).isTrue();
        assertThat(page.nextCursor()).isNotNull();
        assertThat(page.nextCursor().lastZindex()).isEqualTo(101);
        assertThat(page.nextCursor().lastPlotId()).isEqualTo(second.getPlotId());
    }

    @Test
    @DisplayName("E301 游标必须成对、bbox 必须合法，否则 6103")
    void page_validation() {
        assertThatThrownBy(() -> service.page(ROOM_NO, 100, null, null, 20, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_PAGE_INVALID);
        assertThatThrownBy(() -> service.page(ROOM_NO, null, null, List.of(1.0, 2.0), 20, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_PAGE_INVALID);
        assertThatThrownBy(() -> service.page(ROOM_NO, null, null, null, 201, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_PAGE_INVALID);
    }

    @Test
    @DisplayName("E311 导入：按批写入、逐条留痕、最后一条汇总 PLOT_ADD 广播")
    void import_success() throws Exception {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        when(plotMapper.countActiveByRoom(ROOM_ID)).thenReturn(0L);
        when(plotMapper.selectExistingPlotIds(eq(ROOM_ID), anyList())).thenReturn(List.of());
        when(importWriter.insertChunk(any(), anyList(), eq(USER_ID), eq("张三"))).thenReturn(List.of(1L, 2L));

        String json = "["
                + "{\"plotId\":\"6f1c2a90-3b7d-4c55-9e21-000000000011\",\"plotType\":\"ICON\","
                + "\"geom\":{\"type\":\"Point\",\"coordinates\":[116.4,39.9]}},"
                + "{\"plotId\":\"6f1c2a90-3b7d-4c55-9e21-000000000012\",\"plotType\":\"AREA\","
                + "\"geom\":{\"type\":\"Polygon\",\"coordinates\":[[[116.4,39.9],[116.5,39.9],"
                + "[116.5,40.0],[116.4,40.0],[116.4,39.9]]]}}"
                + "]";
        MultipartFile file = multipart(json);

        EmgPlotImportVo vo = service.importPlots(ROOM_NO, file, USER_ID, "张三");

        assertThat(vo.successCount()).isEqualTo(2);
        assertThat(vo.failedItems()).isEmpty();
        ArgumentCaptor<EmgEventAppendCmd> captor = ArgumentCaptor.forClass(EmgEventAppendCmd.class);
        verify(eventService, times(1)).append(captor.capture());
        assertThat(captor.getValue().wsType()).isEqualTo(EmgWsMessageType.PLOT_ADD);
        assertThat(captor.getValue().payload()).containsKey("items");
    }

    @Test
    @DisplayName("E311 导入：几何非法的条目进入 failedItems，不阻塞其余条目")
    void import_partial_failure() throws Exception {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        when(plotMapper.countActiveByRoom(ROOM_ID)).thenReturn(0L);
        when(plotMapper.selectExistingPlotIds(eq(ROOM_ID), anyList())).thenReturn(List.of());
        when(importWriter.insertChunk(any(), anyList(), eq(USER_ID), eq("张三"))).thenReturn(List.of(1L));

        String json = "["
                + "{\"plotId\":\"6f1c2a90-3b7d-4c55-9e21-000000000021\",\"plotType\":\"ICON\","
                + "\"geom\":{\"type\":\"Point\",\"coordinates\":[116.4,39.9]}},"
                + "{\"plotId\":\"6f1c2a90-3b7d-4c55-9e21-000000000022\",\"plotType\":\"LINE\","
                + "\"geom\":{\"type\":\"LineString\",\"coordinates\":[[116.4,39.9]]}}"
                + "]";

        EmgPlotImportVo vo = service.importPlots(ROOM_NO, multipart(json), USER_ID, "张三");

        assertThat(vo.successCount()).isEqualTo(1);
        assertThat(vo.failedItems()).hasSize(1);
        assertThat(vo.failedItems().get(0).index()).isEqualTo(1);
    }

    @Test
    @DisplayName("E311 文件超限返回 6106")
    void import_too_large() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(5L * 1024 * 1024 + 1);

        assertThatThrownBy(() -> service.importPlots(ROOM_NO, file, USER_ID, "张三"))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_FILE_INVALID);
    }

    @Test
    @DisplayName("E312 导出经 SPI-09 返回任务号；平台不可用时 6032 原样抛出")
    void export_delegates_to_task_spi() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("VIEW"));
        when(taskAdapter.submit(any())).thenReturn(42L);
        assertThat(service.export(ROOM_NO, USER_ID).taskId()).isEqualTo("42");

        when(taskAdapter.submit(any())).thenThrow(
                new EmgBizException(EmgErrorCode.PLATFORM_UNAVAILABLE, "平台任务契约未装配"));
        assertThatThrownBy(() -> service.export(ROOM_NO, USER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PLATFORM_UNAVAILABLE);
    }

    @Test
    @DisplayName("留痕与写操作同事务：写方法带 @Transactional(rollbackFor=Exception) 且 append 失败向上传播")
    void write_methods_are_transactional() throws Exception {
        String[] writeMethods = {"create", "update", "delete", "setVisible", "setLocked", "reorder",
                "setPerm", "batchPerm"};
        for (String name : writeMethods) {
            Method method = null;
            for (Method candidate : EmgPlotServiceImpl.class.getDeclaredMethods()) {
                if (candidate.getName().equals(name)) {
                    method = candidate;
                    break;
                }
            }
            assertThat(method).as(name + " 必须存在").isNotNull();
            Transactional tx = method.getAnnotation(Transactional.class);
            assertThat(tx).as(name + " 必须标 @Transactional，保证留痕与写操作同事务").isNotNull();
            assertThat(tx.rollbackFor()).as(name + " 必须对所有异常回滚").contains(Exception.class);
        }

        // append 失败必须让整个方法失败（事务回滚），不能吞掉后返回成功
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, OTHER_ID));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        when(plotMapper.countActiveByRoom(ROOM_ID)).thenReturn(0L);
        when(plotMapper.selectExistingPlotIds(eq(ROOM_ID), anyList())).thenReturn(List.of());
        when(plotMapper.insert(any(EmgPlot.class))).thenReturn(1);
        when(eventService.append(any())).thenThrow(
                new EmgBizException(EmgErrorCode.SNAPSHOT_OR_TEMPLATE_FAILED, "留痕写入失败"));

        assertThatThrownBy(() -> service.create(ROOM_NO, iconCreate(UUID.randomUUID()), USER_ID, "张三"))
                .isInstanceOf(EmgBizException.class);
    }

    @Test
    @DisplayName("ACB-08 受限图形：受众只含创建者/房主/授权部门成员")
    void restricted_plot_audience() {
        EmgRoomMember granted = new EmgRoomMember();
        granted.setUserId(OTHER_ID);
        granted.setDeptId(20L);
        granted.setStatus(EmgMemberStatus.ACTIVE.name());
        EmgRoomMember outsider = new EmgRoomMember();
        outsider.setUserId(30001L);
        outsider.setDeptId(30L);
        outsider.setStatus(EmgMemberStatus.ACTIVE.name());
        when(memberMapper.selectActiveByRoom(ROOM_ID)).thenReturn(List.of(granted, outsider));
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(ROOM_ID, 1L));
        when(roomLookup.findMember(ROOM_ID, USER_ID)).thenReturn(member("EDIT"));
        when(plotMapper.countActiveByRoom(ROOM_ID)).thenReturn(0L);
        when(plotMapper.selectExistingPlotIds(eq(ROOM_ID), anyList())).thenReturn(List.of());
        when(plotMapper.insert(any(EmgPlot.class))).thenReturn(1);

        EmgPlot restricted = plot(PLOT_ID, 1, false, "DEPT");
        restricted.setCreatedBy(USER_ID);
        // 直接验证解析器：DEPT 作用域 + 部门 20 的授权 → 受众含授权部门成员与房主、创建者
        List<EmgPlotPerm> grants = List.of(grantOf(PLOT_ID, "DEPT", 20L, "VIEW"));
        var audience = audienceResolver.audience(room(ROOM_ID, 1L), restricted, grants);
        assertThat(audience).containsExactlyInAnyOrder(USER_ID, OTHER_ID, 1L);
        assertThat(audience).doesNotContain(30001L);
    }

    /* ------------------------------------------------------------------ */

    private EmgRoom room(Long roomId, Long ownerId) {
        EmgRoom room = new EmgRoom();
        room.setRoomId(roomId);
        room.setRoomNo(ROOM_NO);
        room.setOwnerId(ownerId);
        room.setStatus(EmgRoomStatus.OPEN.name());
        room.setExpireAt(OffsetDateTime.now().plusHours(24));
        return room;
    }

    private EmgRoomMember member(String perm) {
        EmgRoomMember member = new EmgRoomMember();
        member.setRoomId(ROOM_ID);
        member.setUserId(USER_ID);
        member.setDeptId(10L);
        member.setPerm(perm);
        member.setStatus(EmgMemberStatus.ACTIVE.name());
        return member;
    }

    private EmgPlot plot(UUID plotId, int version, boolean locked, String scope) {
        EmgPlot plot = new EmgPlot();
        plot.setPlotId(plotId);
        plot.setRoomId(ROOM_ID);
        plot.setPlotType("ICON");
        plot.setGeom("{\"type\":\"Point\",\"coordinates\":[116.4,39.9]}");
        plot.setStyle("{}");
        plot.setZindex(100);
        plot.setLocked(locked);
        plot.setVisible(true);
        plot.setPermScope(scope);
        plot.setVersionNo(version);
        plot.setCreatedBy(USER_ID);
        return plot;
    }

    private EmgPlotPerm grantOf(UUID plotId, String targetType, Long targetId, String perm) {
        EmgPlotPerm grant = new EmgPlotPerm();
        grant.setPlotId(plotId);
        grant.setTargetType(targetType);
        grant.setTargetId(targetId);
        grant.setPerm(perm);
        return grant;
    }

    private JsonNode point() {
        try {
            return objectMapper.readTree("{\"type\":\"Point\",\"coordinates\":[116.4,39.9],\"srid\":4490}");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private EmgPlotCreateDto iconCreate(UUID plotId) {
        return new EmgPlotCreateDto(plotId, "ICON", point(), null, null, null, null, null, null);
    }

    private MultipartFile multipart(String content) throws Exception {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn((long) content.length());
        when(file.getBytes()).thenReturn(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        when(file.getOriginalFilename()).thenReturn("plots.json");
        return file;
    }
}