package com.ruoyi.emg.security;

import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgMemberPerm;
import com.ruoyi.emg.domain.enums.EmgMemberStatus;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import org.springframework.stereotype.Component;

/**
 * 房间准入与席位判权守卫。
 *
 * <p>依据：详设 V1.0 §6.3/§6.4 的接口错误码与 §8.3 表 8-3 的加入分支。
 * 把「房间状态 → 成员状态 → 权限档」三条判定收在一处：这三者是所有房间接口的公共前置，
 * 若每个服务方法各写一遍，迟早会出现某个接口漏判 6009（被移除后仍可读）。</p>
 *
 * <p><b>为什么判定结果用异常而不是布尔</b>：不同失败原因对应不同错误码（6002/6003/6007/6009），
 * 用布尔的调用方只能统一抛「权限不足」，前端就无法区分「房间关了」与「你不在房间里」。
 * 异常在这里承担的是「带码的判定结果」，属于受控流程，不是异常流程。</p>
 *
 * <p><b>为什么房主判定独立于成员记录</b>：建房时写入了房主成员记录（perm=EDIT），
 * 但历史数据或异常回滚可能导致记录缺失；房主身份以 {@code emg_room.owner_id} 为准，
 * 成员记录只是快照，不能因为快照缺失就把房主挡在门外。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgRoomAccessGuard {

    /**
     * 校验房间可读（详情、成员列表、在线状态、补拉）。
     *
     * <p>已关闭/已过期的房间<b>允许读</b>：详设 §6.3 表 6-3 给 E102 的主要错误码只有
     * 6111 与 6008，没有 6002/6003；只读回看是关房后的正常需求（复盘、导出）。
     * 因此这里只做成员校验，状态由响应体里的 status 表达。</p>
     *
     * @param room   房间，非空
     * @param member 当前用户在该房间的成员记录，可为空
     * @throws EmgBizException 非成员抛 6007；已被移除抛 6009
     */
    public void requireReadable(EmgRoom room, EmgRoomMember member) {
        requireStatus(room);
        requireMember(room, member);
    }

    /**
     * 校验房间可写（关闭、修改房间、成员管理）。
     *
     * @param room   房间，非空
     * @param member 当前用户成员记录，可为空
     * @throws EmgBizException 房间已关闭/已过期抛 6002/6003；非成员抛 6007；已被移除抛 6009
     */
    public void requireWritable(EmgRoom room, EmgRoomMember member) {
        EmgRoomStatus status = requireStatus(room);
        if (status == EmgRoomStatus.CLOSED) {
            throw new EmgBizException(EmgErrorCode.ROOM_CLOSED);
        }
        if (status == EmgRoomStatus.EXPIRED) {
            throw new EmgBizException(EmgErrorCode.ROOM_EXPIRED);
        }
        if (status == EmgRoomStatus.ARCHIVED) {
            throw new EmgBizException(EmgErrorCode.SCHEME_STATE_ILLEGAL, "房间已归档，不可修改");
        }
        requireMember(room, member);
    }

    /**
     * 要求操作者是房主。
     *
     * @param room   房间
     * @param userId 当前用户
     * @throws EmgBizException 非房主抛 6008
     */
    public void requireOwner(EmgRoom room, Long userId) {
        if (!isOwner(room, userId)) {
            throw new EmgBizException(EmgErrorCode.PERMISSION_DENIED, "仅房主可执行该操作");
        }
    }

    /**
     * 要求操作者是房主，或至少具备指定档位。
     *
     * @param room     房间
     * @param member   成员记录，可为空
     * @param userId   当前用户
     * @param required 所需权限档
     * @throws EmgBizException 不满足抛 6008
     */
    public void requireOwnerOrPerm(EmgRoom room, EmgRoomMember member, Long userId, EmgMemberPerm required) {
        if (isOwner(room, userId)) {
            return;
        }
        if (member == null || !EmgMemberStatus.ACTIVE.name().equals(member.getStatus())) {
            throw new EmgBizException(EmgErrorCode.PERMISSION_DENIED);
        }
        EmgMemberPerm actual = EmgMemberPerm.fromCode(member.getPerm())
                .orElseThrow(() -> new EmgBizException(EmgErrorCode.PERMISSION_DENIED));
        if (!actual.atLeast(required)) {
            throw new EmgBizException(EmgErrorCode.PERMISSION_DENIED);
        }
    }

    /**
     * 要求目标成员存在且状态正常。
     *
     * @param target 目标成员，可为空
     * @throws EmgBizException 记录缺失抛 6116；已被移除抛 6009
     */
    public void requireActiveMember(EmgRoomMember target) {
        if (target == null) {
            throw new EmgBizException(EmgErrorCode.GRANT_NOT_FOUND, "成员记录不存在");
        }
        if (EmgMemberStatus.REMOVED.name().equals(target.getStatus())) {
            throw new EmgBizException(EmgErrorCode.MEMBER_REMOVED);
        }
    }

    /**
     * 判定是否房主。
     *
     * @param room   房间
     * @param userId 用户 ID
     * @return 是房主返回 true
     */
    public boolean isOwner(EmgRoom room, Long userId) {
        return room != null && userId != null && userId.equals(room.getOwnerId());
    }

    /**
     * 解析房间状态并保证不为空/未知。
     *
     * @param room 房间
     * @return 房间状态
     * @throws EmgBizException 状态为空或未知时抛 6002（库内状态异常按不可用处理，绝不默认放行）
     */
    private EmgRoomStatus requireStatus(EmgRoom room) {
        return EmgRoomStatus.fromCode(room.getStatus())
                .orElseThrow(() -> new EmgBizException(EmgErrorCode.ROOM_CLOSED,
                        "房间状态异常：" + room.getStatus()));
    }

    /**
     * 要求存在有效成员关系。
     *
     * @param room   房间
     * @param member 成员记录，可为空
     */
    private void requireMember(EmgRoom room, EmgRoomMember member) {
        if (member == null) {
            throw new EmgBizException(EmgErrorCode.NOT_ROOM_MEMBER);
        }
        if (EmgMemberStatus.REMOVED.name().equals(member.getStatus())) {
            throw new EmgBizException(EmgErrorCode.MEMBER_REMOVED);
        }
        if (EmgMemberStatus.QUIT.name().equals(member.getStatus())) {
            throw new EmgBizException(EmgErrorCode.NOT_ROOM_MEMBER, "你已退出该房间");
        }
    }
}
