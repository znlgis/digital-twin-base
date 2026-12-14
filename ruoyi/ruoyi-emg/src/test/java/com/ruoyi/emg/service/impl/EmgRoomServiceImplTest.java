package com.ruoyi.emg.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.emg.collab.EmgPresenceRegistry;
import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.collab.EmgRoomNoGenerator;
import com.ruoyi.emg.collab.EmgRoomSeqService;
import com.ruoyi.emg.collab.ws.EmgWsSessionRegistry;
import com.ruoyi.emg.domain.dto.EmgRoomCreateDto;
import com.ruoyi.emg.domain.dto.EmgRoomJoinDto;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgMemberPerm;
import com.ruoyi.emg.domain.enums.EmgMemberStatus;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.domain.vo.EmgRoomCreateVo;
import com.ruoyi.emg.domain.vo.EmgRoomDetailVo;
import com.ruoyi.emg.domain.vo.EmgRoomJoinVo;
import com.ruoyi.emg.log.EmgRoomEventService;
import com.ruoyi.emg.mapper.EmgRoomInviteMapper;
import com.ruoyi.emg.mapper.EmgRoomMapper;
import com.ruoyi.emg.mapper.EmgRoomMemberMapper;
import com.ruoyi.emg.security.EmgPasswordAttemptGuard;
import com.ruoyi.emg.security.EmgRoomAccessGuard;
import com.ruoyi.emg.security.EmgRoomPasswordEncoder;
import com.ruoyi.emg.service.EmgMemberDirectory;
import com.ruoyi.emg.service.spi.EmgBookmarkSpiAdapter;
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
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 会话服务测试。
 *
 * <p>依据：详设 V1.0 §6.3 表 6-3/6-4/6-5、§8.1 状态机、§8.2 建房时序。
 * 用 Mockito 打桩 mapper，配合真实的准入守卫、口令哈希器与失败守卫，
 * 覆盖「建房落 PENDING」「首位成员加入推进 OPEN」「口令错误 6004」「口令锁定 6005」
 * 「满员 6006」「非房主 6008」等分支。</p>
 *
 * <p><b>为什么不用 Spring 容器</b>：这些用例验证的是业务分支，不是装配。
 * 手工装配（见 {@link #buildService}）让依赖一目了然，也避免测试被数据源、MyBatis
 * 与 Redis 的可用性绑架——它们在本机 CI 里都不可用。</p>
 *
 * @author 项目实施组
 */
class EmgRoomServiceImplTest {

    private static final Long OWNER_ID = 10086L;
    private static final Long OTHER_ID = 20001L;

    private final EmgRoomMapper roomMapper = mock(EmgRoomMapper.class);
    private final EmgRoomMemberMapper memberMapper = mock(EmgRoomMemberMapper.class);
    private final EmgRoomInviteMapper inviteMapper = mock(EmgRoomInviteMapper.class);
    private final EmgRoomLookup roomLookup = mock(EmgRoomLookup.class);
    private final EmgRoomNoGenerator noGenerator = mock(EmgRoomNoGenerator.class);
    private final EmgRoomEventService eventService = mock(EmgRoomEventService.class);
    private final EmgRoomSeqService seqService = mock(EmgRoomSeqService.class);
    private final EmgPresenceRegistry presenceRegistry = new EmgPresenceRegistry();
    private final EmgBookmarkSpiAdapter bookmarkAdapter = mock(EmgBookmarkSpiAdapter.class);
    private final EmgMemberDirectory memberDirectory = mock(EmgMemberDirectory.class);
    private final EmgWsSessionRegistry sessionRegistry = mock(EmgWsSessionRegistry.class);
    private final EmgRoomAccessGuard accessGuard = new EmgRoomAccessGuard();
    private final EmgRoomPasswordEncoder passwordEncoder = new EmgRoomPasswordEncoder(1000);
    private final EmgPasswordAttemptGuard attemptGuard = new EmgPasswordAttemptGuard(5, 5,
            java.time.Clock.systemUTC());

    private final EmgRoomServiceImpl service = buildService();

    @Test
    @DisplayName("建房落 PENDING，写入房主 EDIT 席位，口令只存哈希")
    void create_room() {
        when(noGenerator.generate("FIRE")).thenReturn("FIRE202601130001");
        doAnswer(invocation -> {
            EmgRoom room = invocation.getArgument(0);
            room.setRoomId(77L);
            return 1;
        }).when(roomMapper).insert(any(EmgRoom.class));

        EmgRoomCreateVo vo = service.create(new EmgRoomCreateDto("火灾演练", "火灾", "Room123456",
                24, null, 10, Map.of("center", List.of(104.0, 30.6), "zoom", 12)), OWNER_ID, "owner", 20L);

        assertThat(vo.roomNo()).isEqualTo("FIRE202601130001");
        assertThat(vo.roomId()).isEqualTo(77L);
        assertThat(vo.status()).isEqualTo(EmgRoomStatus.PENDING.name());

        ArgumentCaptor<EmgRoom> roomCaptor = ArgumentCaptor.forClass(EmgRoom.class);
        verify(roomMapper).insert(roomCaptor.capture());
        EmgRoom saved = roomCaptor.getValue();
        assertThat(saved.getPasswordHash()).isNotEqualTo("Room123456");
        assertThat(saved.getPasswordSalt()).isNotBlank();
        assertThat(saved.getMaxMembers()).isEqualTo(10);

        ArgumentCaptor<EmgRoomMember> memberCaptor = ArgumentCaptor.forClass(EmgRoomMember.class);
        verify(memberMapper).insert(memberCaptor.capture());
        assertThat(memberCaptor.getValue().getPerm()).isEqualTo(EmgMemberPerm.EDIT.name());
        assertThat(memberCaptor.getValue().getUserId()).isEqualTo(OWNER_ID);
    }

    @Test
    @DisplayName("事件类型非法、有效期越界时抛 6101")
    void create_room_validation() {
        assertThatThrownBy(() -> service.create(new EmgRoomCreateDto("火灾演练", "1BAD", null, 24,
                null, 10, null), OWNER_ID, "owner", 20L))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PARAM_INVALID);
        assertThatThrownBy(() -> service.create(new EmgRoomCreateDto("火灾演练", "FIRE", null, 25,
                null, 10, null), OWNER_ID, "owner", 20L))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PARAM_INVALID);
        verify(roomMapper, never()).insert(any(EmgRoom.class));
    }

    @Test
    @DisplayName("首位成员加入把待开启推进为进行中")
    void join_promotes_pending_to_open() {
        EmgRoom room = room(EmgRoomStatus.PENDING);
        when(roomLookup.requireRoom(room.getRoomNo())).thenReturn(room);
        when(roomLookup.findMember(room.getRoomId(), OTHER_ID)).thenReturn(null);
        when(memberMapper.countActiveByRoom(room.getRoomId())).thenReturn(1);
        when(memberDirectory.lookup(OTHER_ID)).thenReturn(
                new com.ruoyi.emg.domain.dto.EmgMemberInfo(OTHER_ID, "李四", 20L, "应急科"));
        when(seqService.currentMaxSeq(room.getRoomId())).thenReturn(5L);

        EmgRoomJoinVo vo = service.join(room.getRoomNo(), new EmgRoomJoinDto(null, "client-1"),
                OTHER_ID, "lisi", 20L);

        assertThat(vo.perm()).isEqualTo(EmgMemberPerm.VIEW.name());
        assertThat(vo.wsUrl()).isEqualTo("/ws/emg/room/" + room.getRoomNo());
        verify(roomMapper).updateStatus(eq(room.getRoomId()), eq(EmgRoomStatus.OPEN.name()), any());
        verify(eventService).append(any());
    }

    @Test
    @DisplayName("重复加入复用既有权限，不新增成员")
    void join_existing_member_is_idempotent() {
        EmgRoom room = room(EmgRoomStatus.OPEN);
        EmgRoomMember existing = member(room, OTHER_ID, EmgMemberPerm.PLOT, EmgMemberStatus.ACTIVE);
        when(roomLookup.requireRoom(room.getRoomNo())).thenReturn(room);
        when(roomLookup.findMember(room.getRoomId(), OTHER_ID)).thenReturn(existing);
        when(seqService.currentMaxSeq(room.getRoomId())).thenReturn(9L);

        EmgRoomJoinVo vo = service.join(room.getRoomNo(), new EmgRoomJoinDto(null, "client-1"),
                OTHER_ID, "lisi", 20L);

        assertThat(vo.perm()).isEqualTo(EmgMemberPerm.PLOT.name());
        assertThat(vo.maxSeq()).isEqualTo(9L);
        verify(memberMapper, never()).insert(any(EmgRoomMember.class));
    }

    @Test
    @DisplayName("口令错误抛 6004，连续 5 次后锁定抛 6005")
    void wrong_password_then_locked() {
        EmgRoom room = room(EmgRoomStatus.OPEN);
        EmgRoomPasswordEncoder.PasswordHash hash = passwordEncoder.encode("Room123456");
        room.setPasswordHash(hash.hash());
        room.setPasswordSalt(hash.salt());
        when(roomLookup.requireRoom(room.getRoomNo())).thenReturn(room);
        when(roomLookup.findMember(room.getRoomId(), OTHER_ID)).thenReturn(null);
        when(memberMapper.countActiveByRoom(room.getRoomId())).thenReturn(1);

        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.join(room.getRoomNo(),
                    new EmgRoomJoinDto("Wrong123456", "client-1"), OTHER_ID, "lisi", 20L))
                    .extracting(e -> ((EmgBizException) e).getErrorCode())
                    .isEqualTo(EmgErrorCode.ROOM_PASSWORD_WRONG);
        }
        assertThatThrownBy(() -> service.join(room.getRoomNo(),
                new EmgRoomJoinDto("Wrong123456", "client-1"), OTHER_ID, "lisi", 20L))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.ROOM_PASSWORD_LOCKED);
    }

    @Test
    @DisplayName("满员抛 6006，被移除成员抛 6009")
    void full_room_and_removed_member() {
        EmgRoom room = room(EmgRoomStatus.OPEN);
        room.setMaxMembers(2);
        when(roomLookup.requireRoom(room.getRoomNo())).thenReturn(room);
        when(roomLookup.findMember(room.getRoomId(), OTHER_ID)).thenReturn(null);
        when(memberMapper.countActiveByRoom(room.getRoomId())).thenReturn(2);
        assertThatThrownBy(() -> service.join(room.getRoomNo(), new EmgRoomJoinDto(null, "client-1"),
                OTHER_ID, "lisi", 20L))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.ROOM_MEMBER_FULL);

        when(roomLookup.findMember(room.getRoomId(), OTHER_ID))
                .thenReturn(member(room, OTHER_ID, EmgMemberPerm.VIEW, EmgMemberStatus.REMOVED));
        assertThatThrownBy(() -> service.join(room.getRoomNo(), new EmgRoomJoinDto(null, "client-1"),
                OTHER_ID, "lisi", 20L))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.MEMBER_REMOVED);
    }

    @Test
    @DisplayName("已关闭房间加入抛 6002，详情仍可读")
    void closed_room_join_rejected_but_readable() {
        EmgRoom room = room(EmgRoomStatus.CLOSED);
        when(roomLookup.requireRoom(room.getRoomNo())).thenReturn(room);
        when(roomLookup.findMember(room.getRoomId(), OWNER_ID))
                .thenReturn(member(room, OWNER_ID, EmgMemberPerm.EDIT, EmgMemberStatus.ACTIVE));
        when(memberMapper.countActiveByRoom(room.getRoomId())).thenReturn(1);

        EmgRoomDetailVo detail = service.detail(room.getRoomNo(), OWNER_ID);
        assertThat(detail.status()).isEqualTo(EmgRoomStatus.CLOSED.name());
        assertThat(detail.statusLabel()).isEqualTo("已关闭");

        assertThatThrownBy(() -> service.join(room.getRoomNo(), new EmgRoomJoinDto(null, "client-1"),
                OTHER_ID, "lisi", 20L))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.ROOM_CLOSED);
    }

    @Test
    @DisplayName("非房主关闭房间抛 6008")
    void close_requires_owner() {
        EmgRoom room = room(EmgRoomStatus.OPEN);
        when(roomLookup.requireRoom(room.getRoomNo())).thenReturn(room);
        when(roomLookup.findMember(room.getRoomId(), OTHER_ID))
                .thenReturn(member(room, OTHER_ID, EmgMemberPerm.EDIT, EmgMemberStatus.ACTIVE));
        assertThatThrownBy(() -> service.close(room.getRoomNo(), OTHER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PERMISSION_DENIED);
        verify(roomMapper, never()).updateStatus(anyLong(), anyString(), any());
    }

    @Test
    @DisplayName("房主关闭房间：状态置 CLOSED、写留痕、关闭连接")
    void close_by_owner() {
        EmgRoom room = room(EmgRoomStatus.OPEN);
        when(roomLookup.requireRoom(room.getRoomNo())).thenReturn(room);
        service.close(room.getRoomNo(), OWNER_ID);
        verify(roomMapper).updateStatus(eq(room.getRoomId()), eq(EmgRoomStatus.CLOSED.name()), any());
        verify(eventService).append(any());
        verify(sessionRegistry).closeRoom(room.getRoomNo(), "房主已关闭房间");
    }

    @Test
    @DisplayName("分页参数非法抛 6103；正常分页返回我的权限档")
    void page() {
        assertThatThrownBy(() -> service.page(null, null, 1, 201, OWNER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.TRANSPORT_PAGE_INVALID);

        EmgRoom room = room(EmgRoomStatus.OPEN);
        when(roomMapper.selectMyRoomPage(eq(OWNER_ID), any(), any(), eq(0), eq(20)))
                .thenReturn(List.of(room));
        when(roomMapper.countMyRoomPage(eq(OWNER_ID), any(), any())).thenReturn(1L);
        when(memberMapper.selectByRoomsAndUser(any(), eq(OWNER_ID)))
                .thenReturn(List.of(member(room, OWNER_ID, EmgMemberPerm.EDIT, EmgMemberStatus.ACTIVE)));
        var page = service.page(null, null, 1, 20, OWNER_ID);
        assertThat(page.total()).isEqualTo(1L);
        assertThat(page.rows()).hasSize(1);
        assertThat(page.rows().get(0).myPerm()).isEqualTo(EmgMemberPerm.EDIT.name());
    }

    @Test
    @DisplayName("非房主删除房间抛 6008；房主删除置逻辑删除")
    void delete_requires_owner() {
        EmgRoom room = room(EmgRoomStatus.OPEN);
        when(roomLookup.requireRoom(room.getRoomNo())).thenReturn(room);
        assertThatThrownBy(() -> service.delete(room.getRoomNo(), OTHER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PERMISSION_DENIED);
        service.delete(room.getRoomNo(), OWNER_ID);
        verify(roomMapper).markDeleted(eq(room.getRoomId()), any());
    }

    @Test
    @DisplayName("更新成员上限小于当前人数抛 6018")
    void update_max_members_below_current() {
        EmgRoom room = room(EmgRoomStatus.OPEN);
        when(roomLookup.requireRoom(room.getRoomNo())).thenReturn(room);
        when(roomLookup.findMember(room.getRoomId(), OWNER_ID))
                .thenReturn(member(room, OWNER_ID, EmgMemberPerm.EDIT, EmgMemberStatus.ACTIVE));
        when(memberMapper.countActiveByRoom(room.getRoomId())).thenReturn(8);
        assertThatThrownBy(() -> service.update(room.getRoomNo(),
                new com.ruoyi.emg.domain.dto.EmgRoomUpdateDto(null, null, 5, null, null), OWNER_ID))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.VALUE_OUT_OF_RANGE);
    }

    /**
     * 装配被测服务。
     *
     * @return 服务实例
     */
    private EmgRoomServiceImpl buildService() {
        return new EmgRoomServiceImpl(roomMapper, memberMapper, inviteMapper, roomLookup, noGenerator,
                accessGuard, passwordEncoder, attemptGuard, eventService, seqService, presenceRegistry,
                bookmarkAdapter, memberDirectory, sessionRegistry, new ObjectMapper(), 24, 24, 50,
                "/ws/emg/room/");
    }

    /**
     * 房间桩。
     *
     * @param status 状态
     * @return 房间
     */
    private EmgRoom room(EmgRoomStatus status) {
        EmgRoom room = new EmgRoom();
        room.setRoomId(1L);
        room.setRoomNo("FIRE202601130001");
        room.setEventName("火灾演练");
        room.setEventType("FIRE");
        room.setStatus(status.name());
        room.setOwnerId(OWNER_ID);
        room.setMaxMembers(50);
        room.setExpireAt(OffsetDateTime.now().plusHours(24));
        room.setCreateTime(OffsetDateTime.now());
        return room;
    }

    /**
     * 成员桩。
     *
     * @param room   房间
     * @param userId 用户 ID
     * @param perm   权限
     * @param status 状态
     * @return 成员
     */
    private EmgRoomMember member(EmgRoom room, Long userId, EmgMemberPerm perm, EmgMemberStatus status) {
        EmgRoomMember member = new EmgRoomMember();
        member.setMemberId(10L);
        member.setRoomId(room.getRoomId());
        member.setUserId(userId);
        member.setUserName("成员" + userId);
        member.setPerm(perm.name());
        member.setStatus(status.name());
        return member;
    }
}
