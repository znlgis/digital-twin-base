package com.ruoyi.emg.service;

import com.ruoyi.emg.domain.dto.EmgRoomCreateDto;
import com.ruoyi.emg.domain.dto.EmgRoomInviteDto;
import com.ruoyi.emg.domain.dto.EmgRoomJoinDto;
import com.ruoyi.emg.domain.dto.EmgRoomUpdateDto;
import com.ruoyi.emg.domain.vo.EmgRoomCreateVo;
import com.ruoyi.emg.domain.vo.EmgRoomDetailVo;
import com.ruoyi.emg.domain.vo.EmgRoomJoinVo;
import com.ruoyi.emg.domain.vo.EmgRoomPageVo;

/**
 * 会话服务（API-E101—E108）。
 *
 * <p>依据：详设 V1.0 §6.3 表 6-3/6-4/6-5。接口只承诺业务语义，不泄漏实现细节：
 * 数据源切换、事务、SPI 降级都在实现类里，Controller 与 WebSocket 处理器只依赖本接口。</p>
 *
 * <p><b>房间读取原语为什么不在这里</b>：事件服务、WebSocket 握手校验与房间服务都要读房间，
 * 若都经本接口，会形成「房间服务 → 事件服务 → 房间服务」的循环依赖。读取与惰性过期
 * 收敛在 {@code com.ruoyi.emg.collab.EmgRoomLookup}，三处共用同一实现，判定口径仍然只有一份。</p>
 *
 * @author 项目实施组
 */
public interface EmgRoomService {

    /**
     * 创建房间（E101）。
     *
     * @param dto      建房入参
     * @param userId   房主用户 ID
     * @param username 房主登录名，用于冗余 create_by
     * @param deptId   房主部门 ID，可空
     * @return 房间号、主键与到期时间
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 参数非法抛 6101；房间号冲突抛 6104
     */
    EmgRoomCreateVo create(EmgRoomCreateDto dto, Long userId, String username, Long deptId);

    /**
     * 查询房间详情（E102）。
     *
     * @param roomNo 房间号
     * @param userId 当前用户
     * @return 详情
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 房间不存在抛 6111；非成员抛 6007；已关闭/已过期抛 6002/6003
     */
    EmgRoomDetailVo detail(String roomNo, Long userId);

    /**
     * 修改房间（E103）。
     *
     * @param roomNo 房间号
     * @param dto    修改入参
     * @param userId 当前用户
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 房间不存在抛 6111；权限不足抛 6008；已关闭/已过期抛 6002/6003
     */
    void update(String roomNo, EmgRoomUpdateDto dto, Long userId);

    /**
     * 关闭房间（E104）：状态置 CLOSED 并广播 ROOM_CLOSE。
     *
     * @param roomNo 房间号
     * @param userId 当前用户
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 房间不存在抛 6111；非房主抛 6008；已关闭/已过期抛 6002/6003
     */
    void close(String roomNo, Long userId);

    /**
     * 加入房间（E105）。
     *
     * @param roomNo   房间号
     * @param dto      加入入参
     * @param userId   当前用户
     * @param username 当前用户姓名
     * @param deptId   当前用户部门 ID，可空
     * @return 权限档、实时通道地址与当前最大序号
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 房间不存在抛 6111；已关闭/已过期抛 6002/6003；
     *         口令错误抛 6004；锁定抛 6005；满员抛 6006；被移除抛 6009
     */
    EmgRoomJoinVo join(String roomNo, EmgRoomJoinDto dto, Long userId, String username, Long deptId);

    /**
     * 邀请成员（E106）。
     *
     * @param roomNo 房间号
     * @param dto    邀请入参
     * @param userId 当前用户
     * @return 生成的邀请数量
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 房间不存在抛 6111；权限不足抛 6008；批量越界抛 6018
     */
    int invite(String roomNo, EmgRoomInviteDto dto, Long userId);

    /**
     * 我参与的房间分页（E107）。
     *
     * @param keyword  事件名模糊匹配，可空
     * @param status   生效状态过滤，可空
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页条数，上限 200
     * @param userId   当前用户
     * @return 分页结果
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 分页参数非法抛 6103
     */
    EmgRoomPageVo page(String keyword, String status, int pageNum, int pageSize, Long userId);

    /**
     * 逻辑删除房间（E108）。
     *
     * @param roomNo 房间号
     * @param userId 当前用户
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 房间不存在抛 6111；非房主抛 6008；已归档抛 6026
     */
    void delete(String roomNo, Long userId);

}
