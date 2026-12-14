package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgPlotPerm;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/**
 * 图形级权限 Mapper（emg.emg_plot_perm）。
 *
 * <p>依据：详设 V1.0 §5.5 表 5-6/5-7。授权采用 upsert（唯一键 plot_id+target_type+target_id），
 * 而不是「先删后插」：先删后插在同一事务里会产生短暂的「无授权」窗口，
 * 若此刻另一席位读取图形会看到不可见；upsert 让权限变更是一条原子语句。</p>
 *
 * @author 项目实施组
 */
public interface EmgPlotPermMapper {

    /**
     * 查询单图形的全部授权。
     *
     * @param plotId 图形 UUID
     * @return 授权列表，按主键升序；无记录返回空集合
     */
    List<EmgPlotPerm> selectByPlotId(@Param("plotId") UUID plotId);

    /**
     * 批量查询多个图形的授权。
     *
     * <p>批量授权与授权后的受众计算都要用：逐图形查询会形成 N+1。</p>
     *
     * @param plotIds 图形 UUID 列表，不能为空
     * @return 授权列表
     */
    List<EmgPlotPerm> selectByPlotIds(@Param("plotIds") List<UUID> plotIds);

    /**
     * 写入或更新一条授权。
     *
     * @param perm 授权实体
     * @return 影响行数
     */
    int upsert(EmgPlotPerm perm);

    /**
     * 删除一条授权（撤销）。
     *
     * @param plotId     图形 UUID
     * @param targetType 授权对象类型
     * @param targetId   授权对象 ID
     * @return 影响行数；0 表示记录不存在
     */
    int deleteTarget(@Param("plotId") UUID plotId, @Param("targetType") String targetType,
                     @Param("targetId") Long targetId);

    /**
     * 删除单图形的全部授权。
     *
     * <p>逻辑删除图形时调用：图形 UUID 由前端生成，删除后重建同一 UUID 的场景在
     * 离线暂存里真实存在，遗留的授权记录会让新图形继承旧授权。</p>
     *
     * @param plotId 图形 UUID
     * @return 影响行数
     */
    int deleteByPlotId(@Param("plotId") UUID plotId);
}
