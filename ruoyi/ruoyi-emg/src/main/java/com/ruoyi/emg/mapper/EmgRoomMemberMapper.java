package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgRoomMember;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 成员表 Mapper（emg.emg_room_member）。
 *
 * <p>依据：详设 V1.0 §6.4 成员接口。成员记录不物理删除：被移除置 REMOVED，
 * 主动退出置 QUIT，保留记录用于留痕回放与「被移出后重连返回 6009」的判定。</p>
 *
 * @author 项目实施组
 */
public interface EmgRoomMemberMapper {

    /**
     * 插入成员记录。
     *
     * <p>唯一约束 uk_emg_member(room_id, user_id) 是并发重复加入的兜底：
     * 两个请求同时通过「是否成员」检查时，第二条插入会失败，服务层据此回读已有记录。</p>
     *
     * @param member 成员实体
     * @return 影响行数
     */
    int insert(EmgRoomMember member);

    /**
     * 按房间与用户查询成员记录（含非 ACTIVE）。
     *
     * @param roomId 房间 ID
     * @param userId 用户 ID
     * @return 成员实体；不存在返回 null
     */
    EmgRoomMember selectByRoomAndUser(@Param("roomId") Long roomId, @Param("userId") Long userId);

    /**
     * 查询房间内全部在册成员。
     *
     * @param roomId 房间 ID
     * @return 成员列表，按加入时间正序；无数据返回空集合
     */
    List<EmgRoomMember> selectActiveByRoom(@Param("roomId") Long roomId);

    /**
     * 批量查询指定用户在若干房间内的成员记录。
     *
     * <p>房间列表页要显示「我在每个房间的权限」，用一次 IN 查询替代 N 次单查。</p>
     *
     * @param roomIds 房间 ID 集合，不能为空
     * @param userId  用户 ID
     * @return 成员记录列表；无数据返回空集合
     */
    List<EmgRoomMember> selectByRoomsAndUser(@Param("roomIds") Collection<Long> roomIds,
                                             @Param("userId") Long userId);

    /**
     * 统计房间内在册成员数。
     *
     * @param roomId 房间 ID
     * @return 人数
     */
    int countActiveByRoom(@Param("roomId") Long roomId);

    /**
     * 更新成员权限与活跃时间。
     *
     * @param roomId     房间 ID
     * @param userId     用户 ID
     * @param perm       新权限（{@code EmgMemberPerm} 名称）
     * @param activeTime 活跃时间
     * @return 影响行数
     */
    int updatePerm(@Param("roomId") Long roomId, @Param("userId") Long userId, @Param("perm") String perm,
                   @Param("activeTime") OffsetDateTime activeTime);

    /**
     * 更新成员状态（REMOVED / QUIT / ACTIVE）。
     *
     * @param roomId 房间 ID
     * @param userId 用户 ID
     * @param status 目标状态
     * @return 影响行数
     */
    int updateStatus(@Param("roomId") Long roomId, @Param("userId") Long userId, @Param("status") String status);

    /**
     * 刷新在线标记与活跃时间（冷备；权威在线态在在线集合）。
     *
     * @param roomId     房间 ID
     * @param userId     用户 ID
     * @param online     是否在线
     * @param activeTime 活跃时间，可空
     * @return 影响行数
     */
    int updateOnline(@Param("roomId") Long roomId, @Param("userId") Long userId,
                     @Param("online") boolean online, @Param("activeTime") OffsetDateTime activeTime);
}
