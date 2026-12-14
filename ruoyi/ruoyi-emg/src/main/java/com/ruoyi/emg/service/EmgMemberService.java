package com.ruoyi.emg.service;

import com.ruoyi.emg.domain.dto.EmgMemberAddDto;
import com.ruoyi.emg.domain.dto.EmgMemberKickDto;
import com.ruoyi.emg.domain.dto.EmgMemberPermDto;
import com.ruoyi.emg.domain.vo.EmgMemberPermVo;
import com.ruoyi.emg.domain.vo.EmgMemberVo;
import com.ruoyi.emg.domain.vo.EmgPresenceVo;

import java.util.List;

/**
 * 成员服务（API-E201—E206）。
 *
 * <p>依据：详设 V1.0 §6.4 表 6-6/6-7。判权顺序固定为「操作者身份 → 目标成员状态 →
 * 目标是否房主 → 房主是否自降」，三条都通过后才落库，保证同一操作只产生一条留痕。</p>
 *
 * @author 项目实施组
 */
public interface EmgMemberService {

    /**
     * 成员列表（E201）。
     *
     * @param roomNo 房间号
     * @param userId 当前用户
     * @return 成员列表；online 以在线注册表为准
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 房间不存在抛 6111；非成员抛 6007；已关闭/已过期抛 6002/6003
     */
    List<EmgMemberVo> list(String roomNo, Long userId);

    /**
     * 批量添加成员（E202）。
     *
     * @param roomNo 房间号
     * @param dto    入参
     * @param userId 当前用户
     * @return 实际新增的成员数（已存在且正常者跳过）
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 权限不足抛 6008；满员抛 6006；批量越界抛 6018
     */
    int add(String roomNo, EmgMemberAddDto dto, Long userId);

    /**
     * 调整成员权限（E203）。
     *
     * @param roomNo       房间号
     * @param targetUserId 目标用户
     * @param dto          入参
     * @param userId       当前用户
     * @return 新权限与生效序号
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 权限不足抛 6008；成员不存在抛 6116
     */
    EmgMemberPermVo changePerm(String roomNo, Long targetUserId, EmgMemberPermDto dto, Long userId);

    /**
     * 移除成员（E204）。
     *
     * @param roomNo       房间号
     * @param targetUserId 目标用户
     * @param userId       当前用户
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 权限不足抛 6008；成员不存在抛 6116
     */
    void remove(String roomNo, Long targetUserId, Long userId);

    /**
     * 踢出成员（E205）：与移除的差别是带原因，并把原因广播给被踢方。
     *
     * @param roomNo       房间号
     * @param targetUserId 目标用户
     * @param dto          入参
     * @param userId       当前用户
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 权限不足抛 6008；成员不存在抛 6116
     */
    void kick(String roomNo, Long targetUserId, EmgMemberKickDto dto, Long userId);

    /**
     * 在线状态（E206）。
     *
     * @param roomNo 房间号
     * @param userId 当前用户
     * @return 在线人数与游标
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 房间不存在抛 6111；非成员抛 6007；已关闭/已过期抛 6002/6003
     */
    EmgPresenceVo presence(String roomNo, Long userId);
}
