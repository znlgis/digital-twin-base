package com.ruoyi.emg.collab;

import com.ruoyi.emg.domain.entity.EmgRoom;
import com.ruoyi.emg.domain.entity.EmgRoomMember;
import com.ruoyi.emg.domain.enums.EmgRoomStatus;
import com.ruoyi.emg.domain.exception.EmgBizException;
import com.ruoyi.emg.domain.exception.EmgErrorCode;
import com.ruoyi.emg.mapper.EmgRoomMapper;
import com.ruoyi.emg.mapper.EmgRoomMemberMapper;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/**
 * 房间读取原语：按房间号取房间、取成员、惰性判定过期。
 *
 * <p>依据：详设 V1.0 §8.1「到期扫描每小时执行一次」与 §6.3 的错误码。B0 不做定时任务，
 * 到期靠「读时惰性刷新」：任何一次读都会发现 {@code expire_at <= now} 并把它落库为 EXPIRED。
 * 这样列表、详情、握手、补拉看到的状态永远一致，也不会出现「已过期房间仍允许加入」
 * 这种只有等扫描任务跑过才消失的窗口。</p>
 *
 * <h3>为什么单独抽一个类</h3>
 * 房间服务、事件服务、WebSocket 握手都要读房间；若都走 {@code EmgRoomService}，
 * 会形成「房间服务 → 事件服务 → 房间服务」的循环依赖。抽成只依赖 mapper 的读取原语后，
 * 三条路径共用同一份过期判定，且不产生 bean 环。</p>
 *
 * <p><b>为什么过期判定要顺手落库</b>：只改内存里的状态会让「列表显示已过期」与
 * 「库里还是进行中」长期并存，导出报表与运维排查都会以库为准而得出相反结论。
 * 落库是一次单行 UPDATE，成本可忽略。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgRoomLookup {

    private final EmgRoomMapper roomMapper;
    private final EmgRoomMemberMapper memberMapper;

    /**
     * 构造读取原语。
     *
     * @param roomMapper   房间 Mapper
     * @param memberMapper 成员 Mapper
     */
    public EmgRoomLookup(EmgRoomMapper roomMapper, EmgRoomMemberMapper memberMapper) {
        this.roomMapper = roomMapper;
        this.memberMapper = memberMapper;
    }

    /**
     * 按房间号读取房间，并按需把到期房间置为 EXPIRED。
     *
     * @param roomNo 房间号
     * @return 房间实体，状态为生效状态
     * @throws EmgBizException 房间不存在或已逻辑删除抛 6111
     */
    public EmgRoom requireRoom(String roomNo) {
        if (roomNo == null || roomNo.isBlank()) {
            throw new EmgBizException(EmgErrorCode.ROOM_NOT_FOUND);
        }
        EmgRoom room = EmgDataSourceContext.runOnSlave(() -> roomMapper.selectByRoomNo(roomNo));
        if (room == null) {
            throw new EmgBizException(EmgErrorCode.ROOM_NOT_FOUND);
        }
        return EmgDataSourceContext.runOnSlave(() -> refreshExpiry(room));
    }

    /**
     * 按房间号读取房间，不抛异常。
     *
     * @param roomNo 房间号
     * @return 房间实体；不存在返回 null
     */
    public EmgRoom findRoom(String roomNo) {
        if (roomNo == null || roomNo.isBlank()) {
            return null;
        }
        EmgRoom room = EmgDataSourceContext.runOnSlave(() -> roomMapper.selectByRoomNo(roomNo));
        return room == null ? null : EmgDataSourceContext.runOnSlave(() -> refreshExpiry(room));
    }

    /**
     * 查询成员记录（含非 ACTIVE）。
     *
     * @param roomId 房间 ID
     * @param userId 用户 ID
     * @return 成员记录；不存在返回 null
     */
    public EmgRoomMember findMember(Long roomId, Long userId) {
        if (roomId == null || userId == null) {
            return null;
        }
        return EmgDataSourceContext.runOnSlave(() -> memberMapper.selectByRoomAndUser(roomId, userId));
    }

    /**
     * 惰性过期：库内仍是 PENDING/OPEN 但已过 expire_at 时置为 EXPIRED。
     *
     * @param room 房间
     * @return 原对象或刷新后的状态
     */
    public EmgRoom refreshExpiry(EmgRoom room) {
        EmgRoomStatus status = EmgRoomStatus.fromCode(room.getStatus()).orElse(null);
        if (status == null || (status != EmgRoomStatus.PENDING && status != EmgRoomStatus.OPEN)) {
            return room;
        }
        OffsetDateTime expireAt = room.getExpireAt();
        if (expireAt == null || expireAt.isAfter(OffsetDateTime.now())) {
            return room;
        }
        EmgDataSourceContext.runOnSlave(() ->
                roomMapper.updateStatus(room.getRoomId(), EmgRoomStatus.EXPIRED.name(), OffsetDateTime.now()));
        room.setStatus(EmgRoomStatus.EXPIRED.name());
        return room;
    }

    /**
     * 批量把到期房间置为 EXPIRED（供定时任务与运维手工触发）。
     *
     * <p>B0 不注册定时任务（任务编排属 P5），但把入口留出来：
     * 运维在房间堆积导致列表变慢时可以手工触发一次，避免等惰性刷新逐个生效。</p>
     *
     * @param limit 单批条数
     * @return 被更新的行数
     */
    public int expireDueRooms(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        return EmgDataSourceContext.runOnSlave(() -> roomMapper.expireDueRooms(safeLimit));
    }
}
