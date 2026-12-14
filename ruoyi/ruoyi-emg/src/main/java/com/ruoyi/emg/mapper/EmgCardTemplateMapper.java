package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgCardTemplate;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 卡片模板 Mapper（emg.emg_card_template）。
 *
 * <p>依据：详设 §6.7 表 6-13（E607/E608）与 §4.4。E310 卡片渲染直接走
 * {@link #selectById}：卡片弹窗有 2 秒出内容的要求，模板查询必须是单表单行。</p>
 *
 * @author 项目实施组
 */
public interface EmgCardTemplateMapper {

    /**
     * 插入卡片模板。
     *
     * @param template 模板实体
     * @return 影响行数
     */
    int insert(EmgCardTemplate template);

    /**
     * 更新卡片模板（名称、事件类型、字段、跳转模板、状态）。
     *
     * @param template 模板实体，必须带 cardTplId
     * @return 影响行数
     */
    int updateSelective(EmgCardTemplate template);

    /**
     * 按主键查询模板（含停用：E310 需要区分「不存在」与「已停用」的提示）。
     *
     * @param cardTplId 模板 ID
     * @return 模板；不存在返回 null
     */
    EmgCardTemplate selectById(@Param("cardTplId") Long cardTplId);

    /**
     * 分页查询可见卡片模板。
     *
     * @param eventType 事件类型筛选，可空
     * @param keyword   名称关键字，可空
     * @param viewerId  查看者用户 ID
     * @param offset    偏移量
     * @param limit     每页条数
     * @return 模板列表
     */
    List<EmgCardTemplate> selectPage(@Param("eventType") String eventType, @Param("keyword") String keyword,
                                     @Param("viewerId") Long viewerId, @Param("offset") int offset,
                                     @Param("limit") int limit);

    /**
     * 统计总数，条件与 {@link #selectPage} 一致。
     *
     * @param eventType 事件类型
     * @param keyword   关键字
     * @param viewerId  查看者
     * @return 总数
     */
    long countPage(@Param("eventType") String eventType, @Param("keyword") String keyword,
                   @Param("viewerId") Long viewerId);

    /**
     * 统计被图形引用的次数（删除保护）。
     *
     * @param cardTplId 模板 ID
     * @return 引用数
     */
    long countReferencedByPlot(@Param("cardTplId") Long cardTplId);

    /**
     * 更新状态。
     *
     * @param cardTplId 模板 ID
     * @param status    ON/OFF
     * @return 影响行数
     */
    int updateStatus(@Param("cardTplId") Long cardTplId, @Param("status") String status);

    /**
     * 物理删除模板（仅未被引用时调用）。
     *
     * @param cardTplId 模板 ID
     * @return 影响行数
     */
    int deleteById(@Param("cardTplId") Long cardTplId);
}
