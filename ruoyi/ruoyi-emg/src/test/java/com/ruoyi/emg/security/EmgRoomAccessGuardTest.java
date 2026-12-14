package com.ruoyi.emg.security;

import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgMemberPerm;
import com.ruoyi.emg.domain.enums.EmgMemberStatus;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 房间准入与判权守卫测试。
 *
 * <p>依据：详设 V1.0 §6.3/§6.4 的错误码与 §8.3 表 8-3。这里覆盖三类分支：
 * 非成员（6007）、被移除（6009）、权限不足（6008），以及「房主以 owner_id 为准」。</p>
 *
 * @author 项目实施组
 */
class EmgRoomAccessGuardTest {

    private final EmgRoomAccessGuard guard = new EmgRoomAccessGuard();

    @Test
    @DisplayName("非成员读取被拒 6007")
    void non_member_rejected() {
        assertThatThrownBy(() -> guard.requireReadable(room(EmgRoomStatus.OPEN), null))
                .isInstanceOf(EmgBizException.class)
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.NOT_ROOM_MEMBER);
    }

    @Test
    @DisplayName("被移除成员 6009，主动退出按非成员 6007")
    void removed_and_quit_members() {
        EmgRoom room = room(EmgRoomStatus.OPEN);
        assertThatThrownBy(() -> guard.requireReadable(room, member(EmgMemberStatus.REMOVED)))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.MEMBER_REMOVED);
        assertThatThrownBy(() -> guard.requireReadable(room, member(EmgMemberStatus.QUIT)))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.NOT_ROOM_MEMBER);
    }

    @Test
    @DisplayName("已关闭与已过期房间可读（只读回看是正常需求）")
    void closed_and_expired_are_readable() {
        assertThatCode(() -> guard.requireReadable(room(EmgRoomStatus.CLOSED), member(EmgMemberStatus.ACTIVE)))
                .doesNotThrowAnyException();
        assertThatCode(() -> guard.requireReadable(room(EmgRoomStatus.EXPIRED), member(EmgMemberStatus.ACTIVE)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("已关闭/已过期房间写操作被拒 6002/6003")
    void closed_and_expired_are_not_writable() {
        assertThatThrownBy(() -> guard.requireWritable(room(EmgRoomStatus.CLOSED), member(EmgMemberStatus.ACTIVE)))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.ROOM_CLOSED);
        assertThatThrownBy(() -> guard.requireWritable(room(EmgRoomStatus.EXPIRED), member(EmgMemberStatus.ACTIVE)))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.ROOM_EXPIRED);
    }

    @Test
    @DisplayName("权限档不足时 6008，房主不受席位权限限制")
    void permission_levels() {
        EmgRoom room = room(EmgRoomStatus.OPEN);
        EmgRoomMember viewMember = member(EmgMemberStatus.ACTIVE);
        viewMember.setUserId(20001L);
        viewMember.setPerm(EmgMemberPerm.VIEW.name());
        assertThatThrownBy(() -> guard.requireOwnerOrPerm(room, viewMember, 20001L, EmgMemberPerm.PLOT))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PERMISSION_DENIED);
        assertThatCode(() -> guard.requireOwnerOrPerm(room, viewMember, 20001L, EmgMemberPerm.VIEW))
                .doesNotThrowAnyException();
        // 房主即使没有成员记录也按 owner_id 放行
        assertThatCode(() -> guard.requireOwnerOrPerm(room, null, 10086L, EmgMemberPerm.EDIT))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> guard.requireOwner(room, 20001L))
                .extracting(e -> ((EmgBizException) e).getErrorCode())
                .isEqualTo(EmgErrorCode.PERMISSION_DENIED);
    }

    @Test
    @DisplayName("状态为空或未知按不可用处理，绝不默认放行")
    void unknown_status_is_closed() {
        EmgRoom room = new EmgRoom();
        room.setOwnerId(10086L);
        room.setStatus("BROKEN");
        assertThatThrownBy(() -> guard.requireWritable(room, member(EmgMemberStatus.ACTIVE)))
                .isInstanceOf(EmgBizException.class);
    }

    /**
     * 构造房间。
     *
     * @param status 状态
     * @return 房间
     */
    private EmgRoom room(EmgRoomStatus status) {
        EmgRoom room = new EmgRoom();
        room.setRoomId(1L);
        room.setRoomNo("FIRE202601130001");
        room.setOwnerId(10086L);
        room.setStatus(status.name());
        room.setMaxMembers(50);
        return room;
    }

    /**
     * 构造成员。
     *
     * @param status 成员状态
     * @return 成员
     */
    private EmgRoomMember member(EmgMemberStatus status) {
        EmgRoomMember member = new EmgRoomMember();
        member.setRoomId(1L);
        member.setUserId(10086L);
        member.setPerm(EmgMemberPerm.EDIT.name());
        member.setStatus(status.name());
        return member;
    }
}
