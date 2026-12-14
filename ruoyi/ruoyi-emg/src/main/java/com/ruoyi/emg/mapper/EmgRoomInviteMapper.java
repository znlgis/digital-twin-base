package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgRoomInvite;
import org.apache.ibatis.annotations.Param;

/**
 * 邀请表 Mapper（emg.emg_room_invite）。
 *
 * @author 项目实施组
 */
public interface EmgRoomInviteMapper {

    /**
     * 插入邀请记录。
     *
     * @param invite 邀请实体
     * @return 影响行数
     */
    int insert(EmgRoomInvite invite);

    /**
     * 按令牌查询邀请。
     *
     * @param token 令牌
     * @return 邀请实体；不存在返回 null
     */
    EmgRoomInvite selectByToken(@Param("token") String token);

    /**
     * 更新邀请状态。
     *
     * @param inviteId 邀请 ID
     * @param status   目标状态
     * @return 影响行数
     */
    int updateStatus(@Param("inviteId") Long inviteId, @Param("status") String status);

    /**
     * 统计房间内待使用的邀请数。
     *
     * @param roomId 房间 ID
     * @return 数量
     */
    long countPendingByRoom(@Param("roomId") Long roomId);
}
