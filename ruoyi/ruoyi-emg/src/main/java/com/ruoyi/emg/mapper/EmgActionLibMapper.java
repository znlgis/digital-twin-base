package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgActionLib;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 动作库 Mapper（emg.emg_action_lib）。
 *
 * <p>依据：详设 §6.6 表 6-11（E401—E404）与业务方案表 6-8。删除语义由服务层决定：
 * 内置动作与已被绑定引用的动作只能停用（status=OFF），其余才物理删除——
 * 动作是字典数据，没被引用过的行留着只会污染面板。</p>
 *
 * @author 项目实施组
 */
public interface EmgActionLibMapper {

    /**
     * 插入动作。
     *
     * @param action 动作实体
     * @return 影响行数
     */
    int insert(EmgActionLib action);

    /**
     * 更新动作（名称、类型、默认参数、分类、状态）。
     *
     * @param action 动作实体，必须带 actionId
     * @return 影响行数
     */
    int updateSelective(EmgActionLib action);

    /**
     * 按主键查询动作。
     *
     * @param actionId 动作 ID
     * @return 动作；不存在返回 null
     */
    EmgActionLib selectById(@Param("actionId") Long actionId);

    /**
     * 分页查询动作库。
     *
     * @param actionType 类型筛选，可空
     * @param keyword    名称关键字，可空
     * @param status     状态筛选，可空
     * @param offset     偏移量
     * @param limit      每页条数
     * @return 动作列表，内置优先、再按创建时间倒序
     */
    List<EmgActionLib> selectPage(@Param("actionType") String actionType, @Param("keyword") String keyword,
                                  @Param("status") String status, @Param("offset") int offset,
                                  @Param("limit") int limit);

    /**
     * 统计动作总数，条件与 {@link #selectPage} 一致。
     *
     * @param actionType 类型
     * @param keyword    关键字
     * @param status     状态
     * @return 总数
     */
    long countPage(@Param("actionType") String actionType, @Param("keyword") String keyword,
                   @Param("status") String status);

    /**
     * 统计动作被绑定的条数（含已停用绑定，删除保护 6118）。
     *
     * @param actionId 动作 ID
     * @return 绑定条数
     */
    long countBound(@Param("actionId") Long actionId);

    /**
     * 更新状态（下线/上线）。
     *
     * @param actionId 动作 ID
     * @param status   ON/OFF
     * @return 影响行数
     */
    int updateStatus(@Param("actionId") Long actionId, @Param("status") String status);

    /**
     * 物理删除动作（仅未被引用且非内置时调用）。
     *
     * @param actionId 动作 ID
     * @return 影响行数
     */
    int deleteById(@Param("actionId") Long actionId);
}
