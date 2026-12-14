package com.ruoyi.emg.library;

import com.ruoyi.emg.domain.dto.EmgActionBindDto;
import com.ruoyi.emg.domain.dto.EmgActionUpsertDto;
import com.ruoyi.emg.domain.vo.EmgActionBindVo;
import com.ruoyi.emg.domain.vo.EmgActionDeleteVo;
import com.ruoyi.emg.domain.vo.EmgActionPageVo;
import com.ruoyi.emg.domain.vo.EmgActionUnbindVo;
import com.ruoyi.emg.domain.vo.EmgActionVo;

import java.util.UUID;

/**
 * 动作库与图形动作绑定服务（API-E401—E406）。
 *
 * <p>依据：详设 §6.6 表 6-11、业务方案 §5.9 表 5-14/5-15。接口与实现分离的理由与
 * 其余业务域一致：控制器只依赖接口，单测直接构造实现即可，不需要 Spring 容器。</p>
 *
 * @author 项目实施组
 */
public interface EmgActionService {

    /**
     * 动作库分页（E401）。
     *
     * @param actionType 类型筛选，可空
     * @param keyword    名称/分类关键字，可空
     * @param status     状态筛选，可空
     * @param pageNum    页码，从 1 起
     * @param pageSize   每页条数，1—200
     * @return 分页结果
     */
    EmgActionPageVo page(String actionType, String keyword, String status, Integer pageNum, Integer pageSize);

    /**
     * 新增动作（E402）。
     *
     * @param dto    入参
     * @param userId 操作人
     * @return 动作视图
     */
    EmgActionVo create(EmgActionUpsertDto dto, Long userId);

    /**
     * 修改动作（E403）。
     *
     * @param actionId 动作 ID
     * @param dto      入参（只改非空字段）
     * @param userId   操作人
     * @return 动作视图
     */
    EmgActionVo update(Long actionId, EmgActionUpsertDto dto, Long userId);

    /**
     * 删除动作（E404）。
     *
     * <p>内置动作与已被绑定引用的动作不能物理删除（抛 6118），
     * 调用方应改用 {@link #update} 把 status 置 OFF 完成下线。</p>
     *
     * @param actionId 动作 ID
     * @param userId   操作人
     * @return 删除结果
     */
    EmgActionDeleteVo remove(Long actionId, Long userId);

    /**
     * 绑定动作到图形（E405）。
     *
     * <p>校验：房间可写、图形可编辑且未锁定、动作存在且启用、
     * 同图形最多 3 个生效绑定且动作类型不重复（详见实现类 Javadoc）。</p>
     *
     * @param roomNo       房间号
     * @param plotId       图形 UUID
     * @param dto          入参
     * @param userId       操作人
     * @param operatorName 操作人姓名（留痕快照）
     * @return 绑定结果（含 bindId 与广播序号）
     */
    EmgActionBindVo bind(String roomNo, UUID plotId, EmgActionBindDto dto, Long userId, String operatorName);

    /**
     * 解绑动作（E406）。
     *
     * @param roomNo       房间号
     * @param plotId       图形 UUID
     * @param bindId       绑定 ID
     * @param userId       操作人
     * @param operatorName 操作人姓名
     * @return 解绑结果（含广播序号）
     */
    EmgActionUnbindVo unbind(String roomNo, UUID plotId, Long bindId, Long userId, String operatorName);
}
