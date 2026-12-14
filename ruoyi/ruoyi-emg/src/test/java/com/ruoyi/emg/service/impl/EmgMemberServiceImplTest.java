package com.ruoyi.emg.service.impl;

import com.ruoyi.emg.collab.EmgPresenceRegistry;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.collab.ws.EmgWsSessionRegistry;
import com.ruoyi.emg.domain.dto.EmgMemberAddDto;
import com.ruoyi.emg.domain.dto.EmgMemberInfo;
import com.ruoyi.emg.domain.dto.EmgMemberKickDto;
import com.ruoyi.emg.domain.dto.EmgMemberPermDto;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgMemberPerm;
import com.ruoyi.emg.domain.enums.EmgMemberStatus;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgMemberPermVo;
import com.ruoyi.emg.domain.vo.EmgMemberVo;
import com.ruoyi.emg.log.EmgRoomEventService;
import com.ruoyi.emg.mapper.EmgRoomMemberMapper;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import com.ruoyi.emg.service.EmgMemberDirectory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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
 * 成员服务测试。
 *
 * <p>依据：详设 V1.0 §6.4 表 6-6/6-7 与 §8.3 表 8-3。覆盖成员列表的在线合并、
 * 批量加人的满员与权限校验、权限变更的越权分支（房主 / 自己）、移除与踢出的副作用。</p>
 *
 * @author 项目实施组
 */
class EmgMemberServiceImplTest {

    private static final Long OWNER_ID = 10086L;
    private static final Long TARGET_ID = 20001L;
    private static final Long OTHERS_ID = 20002L;
    private static final Long ROOM_ID = 1L;
    private static final String ROOM_NO = "FIRE202601130001";

    private final EmgRoomMemberMapper memberMapper = mock(EmgRoomMemberMapper.class);
    private final EmgRoomLookup roomLookup = mock(EmgRoomLookup.class);
    private final EmgRoomEventService eventService = mock(EmgRoomEventService.class);
    private final EmgPresenceRegistry presenceRegistry = new EmgPresenceRegistry();
    private final EmgWsSessionRegistry sessionRegistry = mock(EmgWsSessionRegistry.class);
    private final EmgMemberDirectory memberDirectory = mock(EmgMemberDirectory.class);

    private final EmgMemberServiceImpl service = new EmgMemberServiceImpl(memberMapper, roomLookup,
            new EmgRoomAccessGuard(), eventService, presenceRegistry, sessionRegistry, memberDirectory);

    @Test
    @DisplayName("成员列表的在线标记以在线注册表为准")
    void list_merges_presence() {
        EmgRoom room = room();
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room);
        when(roomLookup.findMember(ROOM_ID, OWNER_ID)).thenReturn(member(OWNER_ID, EmgMemberPerm.EDIT));
        EmgRoomMember target = member(TARGET_ID, EmgMemberPerm.PLOT);
        when(memberMapper.selectActiveByRoom(ROOM_ID)).thenReturn(List.of(member(OWNER_ID, EmgMemberPerm.EDIT), target));
        presenceRegistry.online(ROOM_NO, TARGET_ID);

        List<EmgMemberVo> members = service.list(ROOM_NO, OWNER_ID);
        assertThat(members).hasSize(2);
        assertThat(members).filteredOn(m -> m.userId().equals(TARGET_ID))
                .singleElement()
                .satisfies(m -> {
                    assertThat(m.online()).isTrue();
                    assertThat(m.permLabel()).isEqualTo("可标绘");
                });
    }

    @Test
    @DisplayName("批量加人：权限不足抛 6008，满员抛 6006")
    void add_member_validation() {
        EmgRoom room = room();
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room);
        // 操作者是 VIEW 席位（非房主）→ 6008；房主按 owner_id 放行，所以这里必须换成非房主
        when(roomLookup.findMember(ROOM_ID, TARGET_ID)).thenReturn(member(TARGET_ID, EmgMemberPerm.VIEW));
        assertThatThrownBy(() -> service.add(ROOM_NO, new EmgMemberAddDto(List.of(OTHERS_ID), "PLOT"), TARGET_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PERMISSION_DENIED);

        // 房主加人，但房间满员 → 6006（加的人必须还不是成员，否则会走「已存在则跳过」分支）
        room.setMaxMembers(2);
        when(roomLookup.findMember(ROOM_ID, OWNER_ID)).thenReturn(member(OWNER_ID, EmgMemberPerm.EDIT));
        when(roomLookup.findMember(ROOM_ID, OTHERS_ID)).thenReturn(null);
        when(memberMapper.countActiveByRoom(ROOM_ID)).thenReturn(2);
        assertThatThrownBy(() -> service.add(ROOM_NO, new EmgMemberAddDto(List.of(OTHERS_ID), "PLOT"), OWNER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.ROOM_MEMBER_FULL);
    }

    @Test
    @DisplayName("批量加人成功：写成员、预约姓名、广播 MEMBER_JOIN")
    void add_member_success() {
        EmgRoom room = room();
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room);
        when(roomLookup.findMember(ROOM_ID, OWNER_ID)).thenReturn(member(OWNER_ID, EmgMemberPerm.EDIT));
        when(roomLookup.findMember(ROOM_ID, TARGET_ID)).thenReturn(null);
        when(memberMapper.countActiveByRoom(ROOM_ID)).thenReturn(1);
        when(memberDirectory.lookup(TARGET_ID)).thenReturn(new EmgMemberInfo(TARGET_ID, "李四", 20L, "应急科"));

        int created = service.add(ROOM_NO, new EmgMemberAddDto(List.of(TARGET_ID), "PLOT"), OWNER_ID);
        assertThat(created).isEqualTo(1);
        verify(memberMapper).insert(any(EmgRoomMember.class));
        verify(eventService).append(any());
    }

    @Test
    @DisplayName("权限变更：不可调整房主、不可自行调整；正常调整返回生效序号")
    void change_perm() {
        EmgRoom room = room();
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room);
        when(roomLookup.findMember(ROOM_ID, OWNER_ID)).thenReturn(member(OWNER_ID, EmgMemberPerm.EDIT));
        when(roomLookup.findMember(ROOM_ID, OWNER_ID)).thenReturn(member(OWNER_ID, EmgMemberPerm.EDIT));
        assertThatThrownBy(() -> service.changePerm(ROOM_NO, OWNER_ID, new EmgMemberPermDto("VIEW"), OWNER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PERMISSION_DENIED);

        EmgRoomMember target = member(TARGET_ID, EmgMemberPerm.VIEW);
        when(roomLookup.findMember(ROOM_ID, TARGET_ID)).thenReturn(target);
        when(eventService.append(any())).thenReturn(88L);
        EmgMemberPermVo vo = service.changePerm(ROOM_NO, TARGET_ID, new EmgMemberPermDto("PLOT"), OWNER_ID);
        assertThat(vo.perm()).isEqualTo(EmgMemberPerm.PLOT.name());
        assertThat(vo.effectSeq()).isEqualTo(88L);
        verify(memberMapper).updatePerm(eq(ROOM_ID), eq(TARGET_ID), eq("PLOT"), any());
    }

    @Test
    @DisplayName("成员记录缺失抛 6116，目标为房主抛 6008")
    void change_perm_missing_target() {
        EmgRoom room = room();
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room);
        when(roomLookup.findMember(ROOM_ID, OWNER_ID)).thenReturn(member(OWNER_ID, EmgMemberPerm.EDIT));
        when(roomLookup.findMember(ROOM_ID, TARGET_ID)).thenReturn(null);
        assertThatThrownBy(() -> service.changePerm(ROOM_NO, TARGET_ID, new EmgMemberPermDto("PLOT"), OWNER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.GRANT_NOT_FOUND);

        when(roomLookup.findMember(ROOM_ID, TARGET_ID)).thenReturn(member(TARGET_ID, EmgMemberPerm.VIEW));
        room.setOwnerId(TARGET_ID);
        assertThatThrownBy(() -> service.changePerm(ROOM_NO, TARGET_ID, new EmgMemberPermDto("PLOT"), OWNER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PERMISSION_DENIED);
    }

    @Test
    @DisplayName("踢出：状态置 REMOVED、广播 MEMBER_LEAVE、断开连接")
    void kick_member() {
        EmgRoom room = room();
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room);
        when(roomLookup.findMember(ROOM_ID, OWNER_ID)).thenReturn(member(OWNER_ID, EmgMemberPerm.EDIT));
        when(roomLookup.findMember(ROOM_ID, TARGET_ID)).thenReturn(member(TARGET_ID, EmgMemberPerm.PLOT));
        presenceRegistry.online(ROOM_NO, TARGET_ID);

        service.kick(ROOM_NO, TARGET_ID, new EmgMemberKickDto("违反纪律"), OWNER_ID);

        verify(memberMapper).updateStatus(ROOM_ID, TARGET_ID, EmgMemberStatus.REMOVED.name());
        verify(memberMapper).updateOnline(eq(ROOM_ID), eq(TARGET_ID), eq(false), any());
        verify(eventService).append(any());
        verify(sessionRegistry).closeUser(eq(ROOM_NO), eq(TARGET_ID), anyString());
        assertThat(presenceRegistry.isOnline(ROOM_NO, TARGET_ID)).isFalse();
    }

    @Test
    @DisplayName("移除自己（非房主）在权限层被拒")
    void remove_requires_perm() {
        EmgRoom room = room();
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room);
        when(roomLookup.findMember(ROOM_ID, TARGET_ID)).thenReturn(member(TARGET_ID, EmgMemberPerm.VIEW));
        assertThatThrownBy(() -> service.remove(ROOM_NO, OWNER_ID, TARGET_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PERMISSION_DENIED);
        verify(memberMapper, never()).updateStatus(anyLong(), anyLong(), anyString());
    }

    @Test
    @DisplayName("在线状态返回人数与游标")
    void presence() {
        EmgRoom room = room();
        when(roomLookup.requireRoom(ROOM_NO)).thenReturn(room);
        when(roomLookup.findMember(ROOM_ID, OWNER_ID)).thenReturn(member(OWNER_ID, EmgMemberPerm.EDIT));
        presenceRegistry.online(ROOM_NO, OWNER_ID);
        presenceRegistry.updateCursor(ROOM_NO, OWNER_ID, "房主", 104.0, 30.6);

        var vo = service.presence(ROOM_NO, OWNER_ID);
        assertThat(vo.onlineCount()).isEqualTo(1);
        assertThat(vo.cursors()).hasSize(1);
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
        room.setOwnerId(OWNER_ID);
        room.setMaxMembers(50);
        room.setStatus(EmgRoomStatus.OPEN.name());
        room.setExpireAt(OffsetDateTime.now().plusHours(24));
        return room;
    }

    /**
     * 成员桩。
     *
     * @param userId 用户 ID
     * @param perm   权限
     * @return 成员
     */
    private EmgRoomMember member(Long userId, EmgMemberPerm perm) {
        EmgRoomMember member = new EmgRoomMember();
        member.setMemberId(10L);
        member.setRoomId(ROOM_ID);
        member.setUserId(userId);
        member.setUserName("成员" + userId);
        member.setPerm(perm.name());
        member.setStatus(EmgMemberStatus.ACTIVE.name());
        member.setLastActiveTime(OffsetDateTime.now());
        return member;
    }
}
