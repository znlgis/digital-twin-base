package com.ruoyi.emg.collab.ws;

import com.ruoyi.emg.collab.EmgRoomLookup;
import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgMemberStatus;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.security.EmgLoginIdentity;
import com.ruoyi.emg.security.EmgTokenAuthenticator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 握手校验测试。
 *
 * <p>依据：详设 V1.0 §3.3 表 3-3（握手校验令牌、成员、房间状态，失败返回 401/403）与
 * §8.3 表 8-3（被移除后重连被拒）。逐分支断言 HTTP 状态与业务码。</p>
 *
 * @author 项目实施组
 */
class EmgRoomHandshakeValidatorTest {

    private static final Long USER_ID = 10086L;
    private static final Long ROOM_ID = 7L;

    private final EmgTokenAuthenticator authenticator = mock(EmgTokenAuthenticator.class);
    private final EmgRoomLookup lookup = mock(EmgRoomLookup.class);
    private final EmgRoomHandshakeValidator validator = new EmgRoomHandshakeValidator(authenticator, lookup);

    @Test
    @DisplayName("令牌无效返回 401/6101")
    void invalid_token() {
        when(authenticator.authenticate(eq("bad"), any())).thenReturn(null);
        EmgHandshakeResult result = validator.validate("ROOM", "bad", "client-1", "0", null);
        assertThat(result.accepted()).isFalse();
        assertThat(result.httpStatus()).isEqualTo(401);
        assertThat(result.errorCode()).isEqualTo(EmgErrorCode.TRANSPORT_PARAM_INVALID);
    }

    @Test
    @DisplayName("房间不存在返回 404/6111")
    void room_missing() {
        when(authenticator.authenticate(eq("t"), any())).thenReturn(identity());
        when(lookup.findRoom("ROOM")).thenReturn(null);
        EmgHandshakeResult result = validator.validate("ROOM", "t", "client-1", "0", null);
        assertThat(result.httpStatus()).isEqualTo(404);
        assertThat(result.errorCode()).isEqualTo(EmgErrorCode.ROOM_NOT_FOUND);
    }

    @Test
    @DisplayName("已关闭房间 403/6002，已过期 403/6003")
    void room_state_rejected() {
        when(authenticator.authenticate(eq("t"), any())).thenReturn(identity());
        when(lookup.findRoom("ROOM")).thenReturn(room(EmgRoomStatus.CLOSED));
        EmgHandshakeResult closed = validator.validate("ROOM", "t", "client-1", "0", null);
        assertThat(closed.httpStatus()).isEqualTo(403);
        assertThat(closed.errorCode()).isEqualTo(EmgErrorCode.ROOM_CLOSED);

        when(lookup.findRoom("ROOM")).thenReturn(room(EmgRoomStatus.EXPIRED));
        EmgHandshakeResult expired = validator.validate("ROOM", "t", "client-1", "0", null);
        assertThat(expired.httpStatus()).isEqualTo(403);
        assertThat(expired.errorCode()).isEqualTo(EmgErrorCode.ROOM_EXPIRED);
    }

    @Test
    @DisplayName("非成员 403/6007，被移除 403/6009")
    void membership_rejected() {
        when(authenticator.authenticate(eq("t"), any())).thenReturn(identity());
        when(lookup.findRoom("ROOM")).thenReturn(room(EmgRoomStatus.OPEN));
        when(lookup.findMember(ROOM_ID, USER_ID)).thenReturn(null);
        EmgHandshakeResult nonMember = validator.validate("ROOM", "t", "client-1", "0", null);
        assertThat(nonMember.httpStatus()).isEqualTo(403);
        assertThat(nonMember.errorCode()).isEqualTo(EmgErrorCode.NOT_ROOM_MEMBER);

        when(lookup.findMember(ROOM_ID, USER_ID)).thenReturn(member(EmgMemberStatus.REMOVED));
        EmgHandshakeResult removed = validator.validate("ROOM", "t", "client-1", "0", null);
        assertThat(removed.httpStatus()).isEqualTo(403);
        assertThat(removed.errorCode()).isEqualTo(EmgErrorCode.MEMBER_REMOVED);
    }

    @Test
    @DisplayName("clientId 缺失返回 400/6101")
    void client_id_required() {
        when(authenticator.authenticate(eq("t"), any())).thenReturn(identity());
        when(lookup.findRoom("ROOM")).thenReturn(room(EmgRoomStatus.OPEN));
        when(lookup.findMember(ROOM_ID, USER_ID)).thenReturn(member(EmgMemberStatus.ACTIVE));
        EmgHandshakeResult result = validator.validate("ROOM", "t", " ", "0", null);
        assertThat(result.httpStatus()).isEqualTo(400);
        assertThat(result.errorCode()).isEqualTo(EmgErrorCode.TRANSPORT_PARAM_INVALID);
    }

    @Test
    @DisplayName("校验通过：返回身份、clientId 与解析后的 lastSeq")
    void accepted() {
        when(authenticator.authenticate(eq("t"), any())).thenReturn(identity());
        when(lookup.findRoom("ROOM")).thenReturn(room(EmgRoomStatus.OPEN));
        when(lookup.findMember(ROOM_ID, USER_ID)).thenReturn(member(EmgMemberStatus.ACTIVE));
        EmgHandshakeResult result = validator.validate("ROOM", "t", "client-abc", "42", null);
        assertThat(result.accepted()).isTrue();
        assertThat(result.identity().userId()).isEqualTo(USER_ID);
        assertThat(result.clientId()).isEqualTo("client-abc");
        assertThat(result.lastSeq()).isEqualTo(42L);
    }

    @Test
    @DisplayName("lastSeq 非法或大于服务端最大序号时不拒绝连接")
    void last_seq_is_lenient() {
        when(authenticator.authenticate(eq("t"), any())).thenReturn(identity());
        when(lookup.findRoom("ROOM")).thenReturn(room(EmgRoomStatus.OPEN));
        when(lookup.findMember(ROOM_ID, USER_ID)).thenReturn(member(EmgMemberStatus.ACTIVE));
        assertThat(validator.validate("ROOM", "t", "client-abc", "abc", null).accepted()).isTrue();
        assertThat(validator.validate("ROOM", "t", "client-abc", "-5", null).lastSeq()).isZero();
        assertThat(validator.validate("ROOM", "t", "client-abc", "999999", null).accepted()).isTrue();
    }

    /**
     * 登录身份桩。
     *
     * @return 身份
     */
    private EmgLoginIdentity identity() {
        return new EmgLoginIdentity(USER_ID, "张三", 20L);
    }

    /**
     * 房间桩。
     *
     * @param status 状态
     * @return 房间
     */
    private EmgRoom room(EmgRoomStatus status) {
        EmgRoom room = new EmgRoom();
        room.setRoomId(ROOM_ID);
        room.setRoomNo("ROOM");
        room.setOwnerId(1L);
        room.setStatus(status.name());
        return room;
    }

    /**
     * 成员桩。
     *
     * @param status 成员状态
     * @return 成员
     */
    private EmgRoomMember member(EmgMemberStatus status) {
        EmgRoomMember member = new EmgRoomMember();
        member.setRoomId(ROOM_ID);
        member.setUserId(USER_ID);
        member.setPerm("VIEW");
        member.setStatus(status.name());
        return member;
    }
}
