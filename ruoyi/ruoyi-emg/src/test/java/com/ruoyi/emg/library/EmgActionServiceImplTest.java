package com.ruoyi.emg.library;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.domain.dto.EmgActionBindDto;
import com.ruoyi.emg.domain.dto.EmgActionUpsertDto;
import com.ruoyi.emg.domain.dto.EmgEventAppendCmd;
import com.ruoyi.emg.domain.entity.EmgActionLib;
import com.ruoyi.emg.domain.entity.EmgPlot;
import com.ruoyi.emg.domain.entity.EmgPlotAction;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgMemberStatus;
import com.ruoyi.emg.domain.enums.EmgPlotOpType;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.domain.enums.EmgWsMessageType;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgActionBindVo;
import com.ruoyi.emg.log.EmgRoomEventService;
import com.ruoyi.emg.mapper.EmgActionLibMapper;
import com.ruoyi.emg.mapper.EmgPlotActionMapper;
import com.ruoyi.emg.mapper.EmgPlotMapper;
import com.ruoyi.emg.mapper.EmgPlotPermMapper;
import com.ruoyi.emg.plot.EmgPlotPermEvaluator;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 动作服务测试（E401—E406）。
 *
 * <p>覆盖任务书要求的「动作绑定 3 个上限与类型去重」，并补齐删除保护（6118）、
 * 图形锁（6012）、重复绑定（6019）、时长越界（6018）与解绑缺失（6116）。</p>
 *
 * <p>手工装配而不是起容器：这些用例全部是判定分支，依赖越少越能一眼看出
 * 「哪个桩数据对应哪条规则」。</p>
 *
 * @author 项目实施组
 */
class EmgActionServiceImplTest {

    private static final Long ROOM_ID = 1L;
    private static final String ROOM_NO = "FIRE202601130001";
    private static final Long OWNER_ID = 10086L;
    private static final Long EDITOR_ID = 20001L;
    private static final UUID PLOT_ID = UUID.fromString("6f1c2a90-3b7d-4c55-9e21-000000000001");
    private static final Long ACTION_ID = 31L;

    private final EmgActionLibMapper actionMapper = mock(EmgActionLibMapper.class);
    private final EmgPlotActionMapper bindingMapper = mock(EmgPlotActionMapper.class);
    private final EmgPlotMapper plotMapper = mock(EmgPlotMapper.class);
    private final EmgPlotPermMapper permMapper = mock(EmgPlotPermMapper.class);
    private final EmgRoomLookup roomLookup = mock(EmgRoomLookup.class);
    private final EmgRoomEventService eventService = mock(EmgRoomEventService.class);

    private final EmgRoomAccessGuard accessGuard = new EmgRoomAccessGuard();
    private final EmgPlotPermEvaluator permEvaluator = new EmgPlotPermEvaluator();
    private final EmgActionParamsValidator paramsValidator = new EmgActionParamsValidator();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final EmgActionServiceImpl service = new EmgActionServiceImpl(actionMapper, bindingMapper,
            plotMapper, permMapper, roomLookup, accessGuard, eventService, permEvaluator, paramsValidator,
            objectMapper);

    {
        when(eventService.append(any())).thenReturn(7L);
        when(bindingMapper.selectActiveByPlot(any())).thenReturn(List.of());
        // MyBatis 的 useGeneratedKeys 在真实库上回填主键；mock 里需要手动模拟这一步
        when(bindingMapper.insert(any(EmgPlotAction.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, EmgPlotAction.class).setBindId(21L);
            return 1;
        });
    }

    @Test
    @DisplayName("E405：同一图形已绑满 3 个动作时，第 4 个返回 6018")
    void bind_rejects_fourth_action() {
        givenOwnerRoomAndPublicPlot(false);
        when(bindingMapper.selectActiveByPlotAndType(eq(PLOT_ID), eq("BLINK"))).thenReturn(null);
        when(bindingMapper.countActiveByPlot(PLOT_ID)).thenReturn(3L);

        assertThatThrownBy(() -> service.bind(ROOM_NO, PLOT_ID, bindDto(ACTION_ID, null, null, null),
                OWNER_ID, "张三"))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.VALUE_OUT_OF_RANGE.getCode());
        verify(bindingMapper, never()).insert(any());
    }

    @Test
    @DisplayName("E405：同类型已被另一个动作占用时返回 6019（类型不重复）")
    void bind_rejects_duplicated_action_type() {
        givenOwnerRoomAndPublicPlot(false);
        EmgPlotAction occupied = new EmgPlotAction();
        occupied.setBindId(9L);
        occupied.setPlotId(PLOT_ID);
        occupied.setActionId(99L);
        occupied.setActionType("BLINK");
        when(bindingMapper.selectActiveByPlotAndType(eq(PLOT_ID), eq("BLINK"))).thenReturn(occupied);

        assertThatThrownBy(() -> service.bind(ROOM_NO, PLOT_ID, bindDto(ACTION_ID, null, null, null),
                OWNER_ID, "张三"))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.ACTION_BIND_EXISTS.getCode());
    }

    @Test
    @DisplayName("E405：同一动作重复绑定未声明覆盖返回 6019，声明覆盖则更新原绑定")
    void bind_same_action_requires_override() {
        givenOwnerRoomAndPublicPlot(false);
        EmgPlotAction existing = new EmgPlotAction();
        existing.setBindId(11L);
        existing.setPlotId(PLOT_ID);
        existing.setActionId(ACTION_ID);
        existing.setActionType("BLINK");
        existing.setStatus("ON");
        // 同一动作的绑定行既参与「是否已生效」判定，也参与「同类型去重」判定
        when(bindingMapper.selectByPlotAndAction(PLOT_ID, ACTION_ID)).thenReturn(existing);
        when(bindingMapper.selectActiveByPlotAndType(eq(PLOT_ID), eq("BLINK"))).thenReturn(existing);

        assertThatThrownBy(() -> service.bind(ROOM_NO, PLOT_ID, bindDto(ACTION_ID, null, null, null),
                OWNER_ID, "张三"))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.ACTION_BIND_EXISTS.getCode());

        EmgActionBindVo result = service.bind(ROOM_NO, PLOT_ID,
                bindDto(ACTION_ID, 2000, 3, Boolean.TRUE), OWNER_ID, "张三");
        assertThat(result.bindId()).isEqualTo(11L);
        assertThat(result.durationMs()).isEqualTo(2000);
        assertThat(result.loopCount()).isEqualTo(3);
        verify(bindingMapper).updateByBindId(any());
        verify(bindingMapper, never()).insert(any());
    }

    @Test
    @DisplayName("E405：解绑（status=OFF）后重新绑定同一动作走 UPDATE，不撞 (plot_id, action_id) 唯一约束")
    void bind_revives_deactivated_binding_instead_of_insert() {
        givenOwnerRoomAndPublicPlot(false);
        EmgPlotAction deactivated = new EmgPlotAction();
        deactivated.setBindId(31L);
        deactivated.setPlotId(PLOT_ID);
        deactivated.setActionId(ACTION_ID);
        deactivated.setActionType("BLINK");
        deactivated.setStatus("OFF");
        when(bindingMapper.selectByPlotAndAction(PLOT_ID, ACTION_ID)).thenReturn(deactivated);
        when(bindingMapper.selectActiveByPlotAndType(eq(PLOT_ID), eq("BLINK"))).thenReturn(null);
        when(bindingMapper.countActiveByPlot(PLOT_ID)).thenReturn(0L);

        EmgActionBindVo result = service.bind(ROOM_NO, PLOT_ID, bindDto(ACTION_ID, 2000, 2, null),
                OWNER_ID, "张三");
        assertThat(result.bindId()).isEqualTo(31L);
        verify(bindingMapper).updateByBindId(any());
        verify(bindingMapper, never()).insert(any());
    }

    @Test
    @DisplayName("E405：图形已锁定时返回 6012（非房主、非创建者、无 EDIT 授权）")
    void bind_rejects_locked_plot() {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(OWNER_ID));
        when(roomLookup.findMember(ROOM_ID, EDITOR_ID)).thenReturn(member("EDIT", EmgMemberStatus.ACTIVE));
        EmgPlot plot = publicPlot();
        plot.setLocked(true);
        when(plotMapper.selectByRoomAndPlot(ROOM_ID, PLOT_ID)).thenReturn(plot);
        when(permMapper.selectByPlotId(PLOT_ID)).thenReturn(List.of());
        when(actionMapper.selectById(ACTION_ID)).thenReturn(action("BLINK", "ON"));

        assertThatThrownBy(() -> service.bind(ROOM_NO, PLOT_ID, bindDto(ACTION_ID, null, null, null),
                EDITOR_ID, "李四"))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.PLOT_LOCKED.getCode());
    }

    @Test
    @DisplayName("E405：绑定成功时写 ACTION 留痕并广播 PLOT_ACTION，载荷含图形与绑定列表")
    void bind_success_appends_action_event() {
        givenOwnerRoomAndPublicPlot(false);
        when(bindingMapper.selectActiveByPlotAndType(eq(PLOT_ID), eq("BLINK"))).thenReturn(null);
        when(bindingMapper.countActiveByPlot(PLOT_ID)).thenReturn(1L);
        service.bind(ROOM_NO, PLOT_ID, bindDto(ACTION_ID, 1500, 2, null), OWNER_ID, "张三");

        ArgumentCaptor<EmgEventAppendCmd> captor = ArgumentCaptor.forClass(EmgEventAppendCmd.class);
        verify(eventService).append(captor.capture());
        EmgEventAppendCmd cmd = captor.getValue();
        assertThat(cmd.opType()).isEqualTo(EmgPlotOpType.ACTION);
        assertThat(cmd.wsType()).isEqualTo(EmgWsMessageType.PLOT_ACTION);
        assertThat(cmd.plotId()).isEqualTo(PLOT_ID);
        assertThat(cmd.payload()).containsEntry("plotId", PLOT_ID.toString());
        assertThat(cmd.payload()).containsKey("bindings");
    }

    @Test
    @DisplayName("E405：时长超出类型区间返回 6018")
    void bind_rejects_duration_out_of_range() {
        givenOwnerRoomAndPublicPlot(false);
        assertThatThrownBy(() -> service.bind(ROOM_NO, PLOT_ID, bindDto(ACTION_ID, 100, 1, null),
                OWNER_ID, "张三"))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.VALUE_OUT_OF_RANGE.getCode());
    }

    @Test
    @DisplayName("E404：内置动作与已被引用的动作不能物理删除，返回 6118")
    void remove_rejects_builtin_and_referenced() {
        EmgActionLib builtin = action("BLINK", "ON");
        builtin.setBuiltin(Boolean.TRUE);
        when(actionMapper.selectById(ACTION_ID)).thenReturn(builtin);
        assertThatThrownBy(() -> service.remove(ACTION_ID, OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.ACTION_REFERENCED.getCode());

        EmgActionLib custom = action("BLINK", "ON");
        custom.setBuiltin(Boolean.FALSE);
        when(actionMapper.selectById(ACTION_ID)).thenReturn(custom);
        when(actionMapper.countBound(ACTION_ID)).thenReturn(2L);
        assertThatThrownBy(() -> service.remove(ACTION_ID, OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.ACTION_REFERENCED.getCode());
        verify(actionMapper, never()).deleteById(anyLong());
    }

    @Test
    @DisplayName("E404：未被引用的自定义动作可物理删除")
    void remove_deletes_unreferenced_action() {
        EmgActionLib custom = action("SCALE", "ON");
        custom.setBuiltin(Boolean.FALSE);
        when(actionMapper.selectById(ACTION_ID)).thenReturn(custom);
        when(actionMapper.countBound(ACTION_ID)).thenReturn(0L);

        assertThat(service.remove(ACTION_ID, OWNER_ID).deleted()).isTrue();
        verify(actionMapper).deleteById(ACTION_ID);
    }

    @Test
    @DisplayName("E402：参数类型非法返回 6018；名称过短返回 6108")
    void create_validates_name_and_params() {
        assertThatThrownBy(() -> service.create(new EmgActionUpsertDto("x", "BLINK",
                Map.of(), null, null), OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_FIELD_OUT_OF_RANGE.getCode());

        assertThatThrownBy(() -> service.create(new EmgActionUpsertDto("闪烁动作", "SHAKE",
                Map.of(), null, null), OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.VALUE_OUT_OF_RANGE.getCode());

        assertThatThrownBy(() -> service.create(new EmgActionUpsertDto("闪烁动作", "BLINK",
                Map.of("frequency", 99), null, null), OWNER_ID))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.VALUE_OUT_OF_RANGE.getCode());
    }

    @Test
    @DisplayName("E406：解绑不存在的绑定返回 6116")
    void unbind_missing_binding_returns_6116() {
        givenOwnerRoomAndPublicPlot(false);
        when(bindingMapper.selectByBindId(99L)).thenReturn(null);
        assertThatThrownBy(() -> service.unbind(ROOM_NO, PLOT_ID, 99L, OWNER_ID, "张三"))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getCode())
                .isEqualTo(EmgErrorCode.GRANT_NOT_FOUND.getCode());
    }

    @Test
    @DisplayName("E406：解绑成功时逻辑停用并广播 PLOT_ACTION")
    void unbind_success_deactivates() {
        givenOwnerRoomAndPublicPlot(false);
        EmgPlotAction binding = new EmgPlotAction();
        binding.setBindId(12L);
        binding.setPlotId(PLOT_ID);
        binding.setActionId(ACTION_ID);
        when(bindingMapper.selectByBindId(12L)).thenReturn(binding);

        service.unbind(ROOM_NO, PLOT_ID, 12L, OWNER_ID, "张三");
        verify(bindingMapper).deactivate(12L);
        ArgumentCaptor<EmgEventAppendCmd> captor = ArgumentCaptor.forClass(EmgEventAppendCmd.class);
        verify(eventService).append(captor.capture());
        assertThat(captor.getValue().wsType()).isEqualTo(EmgWsMessageType.PLOT_ACTION);
    }

    /**
     * 构造房主 + OPEN 房间 + 未锁定的 PUBLIC 图形。
     *
     * @param locked 是否锁定
     */
    private void givenOwnerRoomAndPublicPlot(boolean locked) {
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room(OWNER_ID));
        when(roomLookup.findMember(ROOM_ID, OWNER_ID)).thenReturn(member("EDIT", EmgMemberStatus.ACTIVE));
        EmgPlot plot = publicPlot();
        plot.setLocked(locked);
        when(plotMapper.selectByRoomAndPlot(ROOM_ID, PLOT_ID)).thenReturn(plot);
        when(permMapper.selectByPlotId(PLOT_ID)).thenReturn(List.of());
        when(actionMapper.selectById(ACTION_ID)).thenReturn(action("BLINK", "ON"));
    }

    /**
     * 构造绑定入参。
     *
     * @param actionId 动作 ID
     * @param duration 时长
     * @param loop     循环次数
     * @param override 是否覆盖
     * @return 入参
     */
    private EmgActionBindDto bindDto(Long actionId, Integer duration, Integer loop, Boolean override) {
        return new EmgActionBindDto(actionId, Map.of("frequency", 2), duration, loop, override);
    }

    /**
     * 房间。
     *
     * @param ownerId 房主
     * @return 房间
     */
    private EmgRoom room(Long ownerId) {
        EmgRoom room = new EmgRoom();
        room.setRoomId(ROOM_ID);
        room.setRoomNo(ROOM_NO);
        room.setOwnerId(ownerId);
        room.setStatus(EmgRoomStatus.OPEN.name());
        room.setEventType("FIRE");
        return room;
    }

    /**
     * 成员。
     *
     * @param perm   权限
     * @param status 状态
     * @return 成员
     */
    private EmgRoomMember member(String perm, EmgMemberStatus status) {
        EmgRoomMember member = new EmgRoomMember();
        member.setRoomId(ROOM_ID);
        member.setUserId(OWNER_ID);
        member.setPerm(perm);
        member.setStatus(status.name());
        member.setDeptId(9L);
        return member;
    }

    /**
     * PUBLIC 图形。
     *
     * @return 图形
     */
    private EmgPlot publicPlot() {
        EmgPlot plot = new EmgPlot();
        plot.setPlotId(PLOT_ID);
        plot.setRoomId(ROOM_ID);
        plot.setPlotType("ICON");
        plot.setPermScope("PUBLIC");
        plot.setLocked(Boolean.FALSE);
        plot.setVisible(Boolean.TRUE);
        plot.setVersionNo(1);
        plot.setCreatedBy(OWNER_ID);
        plot.setZindex(100);
        return plot;
    }

    /**
     * 动作。
     *
     * @param type   类型
     * @param status 状态
     * @return 动作
     */
    private EmgActionLib action(String type, String status) {
        EmgActionLib action = new EmgActionLib();
        action.setActionId(ACTION_ID);
        action.setActionName("闪烁");
        action.setActionType(type);
        action.setParamsDefault("{\"frequency\":2,\"color\":\"#FF3B30\",\"opacity\":1.0}");
        action.setBuiltin(Boolean.FALSE);
        action.setStatus(status);
        action.setCreateTime(OffsetDateTime.now());
        return action;
    }
}
