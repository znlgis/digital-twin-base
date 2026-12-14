package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgPlotAction;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/**
 * 图形动作绑定 Mapper（emg.emg_plot_action，表在 E1_2）。
 *
 * <p>依据：详设 §6.6 表 6-11（E405/E406）与业务方案 §5.9 表 5-15。
 * 查询一律连 {@code emg_action_lib} 取 action_type / action_name：
 * 「同一图形动作类型不重复」的判定需要类型，而绑定表只存 action_id；
 * 若先查绑定再逐个查动作库，一个图形 3 条绑定就是 4 次往返。</p>
 *
 * @author 项目实施组
 */
public interface EmgPlotActionMapper {

    /**
     * 插入绑定并回填 bind_id。
     *
     * @param binding 绑定实体
     * @return 影响行数
     */
    int insert(EmgPlotAction binding);

    /**
     * 按 bind_id 更新参数、时长、循环次数与状态（覆盖绑定）。
     *
     * @param binding 绑定实体，必须带 bindId
     * @return 影响行数
     */
    int updateByBindId(EmgPlotAction binding);

    /**
     * 按 bind_id 查询绑定（连动作库取类型与名称）。
     *
     * @param bindId 绑定 ID
     * @return 绑定；不存在返回 null
     */
    EmgPlotAction selectByBindId(@Param("bindId") Long bindId);

    /**
     * 查询图形的生效绑定（status=ON），连动作库取类型与名称。
     *
     * @param plotId 图形 UUID
     * @return 绑定列表，按 bind_id 升序
     */
    List<EmgPlotAction> selectActiveByPlot(@Param("plotId") UUID plotId);

    /**
     * 查询图形在指定动作类型上的生效绑定（类型去重判定）。
     *
     * @param plotId     图形 UUID
     * @param actionType 动作类型
     * @return 绑定；不存在返回 null
     */
    EmgPlotAction selectActiveByPlotAndType(@Param("plotId") UUID plotId,
                                            @Param("actionType") String actionType);

    /**
     * 按图形与动作查询绑定（<b>不过滤 status</b>）。
     *
     * <p>为什么需要这个方法：解绑是逻辑停用（status=OFF、保留行），而
     * {@code uk_emg_plot_action(plot_id, action_id)} 是物理唯一约束。若重新绑定同一动作时直接
     * INSERT，会撞唯一约束并<b>中止整个事务</b>（PostgreSQL 的唯一冲突不是只回滚该语句），
     * 表现为「解绑后再也绑不回去」。因此插入前先按 (plotId, actionId) 查一次，
     * 命中的旧行（无论 ON/OFF）走 UPDATE 复活。</p>
     *
     * @param plotId   图形 UUID
     * @param actionId 动作 ID
     * @return 绑定；不存在返回 null
     */
    EmgPlotAction selectByPlotAndAction(@Param("plotId") UUID plotId, @Param("actionId") Long actionId);

    /**
     * 统计图形生效绑定数（最多 3 个的上限判定）。
     *
     * @param plotId 图形 UUID
     * @return 生效绑定数
     */
    long countActiveByPlot(@Param("plotId") UUID plotId);

    /**
     * 逻辑停用绑定（解绑：status=OFF，保留行以便已归档快照可反查）。
     *
     * @param bindId 绑定 ID
     * @return 影响行数
     */
    int deactivate(@Param("bindId") Long bindId);

    /**
     * 查询房间内全部图形绑定的生效动作（方案快照用）。
     *
     * @param roomId 房间 ID
     * @return 绑定列表（含 plot_id、action_id、类型、参数、时长、循环）
     */
    List<EmgPlotAction> selectActiveByRoom(@Param("roomId") Long roomId);
}
