package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgTextTemplate;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 文本模板 Mapper（emg.emg_text_template）。
 *
 * <p>依据：详设 §6.7 表 6-13（E605/E606）与业务方案 §5.10。分页把可见性放进 SQL：
 * PERSONAL 模板只对属主可见（见 {@code EmgTemplateServiceImpl} 的口径说明）。</p>
 *
 * @author 项目实施组
 */
public interface EmgTextTemplateMapper {

    /**
     * 插入文本模板。
     *
     * @param template 模板实体
     * @return 影响行数
     */
    int insert(EmgTextTemplate template);

    /**
     * 更新文本模板（名称、样式、状态）。
     *
     * @param template 模板实体，必须带 textTplId
     * @return 影响行数
     */
    int updateSelective(EmgTextTemplate template);

    /**
     * 按主键查询模板。
     *
     * @param textTplId 模板 ID
     * @return 模板；不存在返回 null
     */
    EmgTextTemplate selectById(@Param("textTplId") Long textTplId);

    /**
     * 分页查询可见文本模板。
     *
     * @param textType 类型筛选，可空
     * @param keyword  名称关键字，可空
     * @param viewerId 查看者用户 ID
     * @param offset   偏移量
     * @param limit    每页条数
     * @return 模板列表
     */
    List<EmgTextTemplate> selectPage(@Param("textType") String textType, @Param("keyword") String keyword,
                                     @Param("viewerId") Long viewerId, @Param("offset") int offset,
                                     @Param("limit") int limit);

    /**
     * 统计总数，条件与 {@link #selectPage} 一致。
     *
     * @param textType 类型
     * @param keyword  关键字
     * @param viewerId 查看者
     * @return 总数
     */
    long countPage(@Param("textType") String textType, @Param("keyword") String keyword,
                   @Param("viewerId") Long viewerId);

    /**
     * 统计被文本图形引用的次数（删除保护）。
     *
     * @param textTplId 模板 ID
     * @return 引用数
     */
    long countReferencedByPlot(@Param("textTplId") Long textTplId);

    /**
     * 更新状态。
     *
     * @param textTplId 模板 ID
     * @param status    ON/OFF
     * @return 影响行数
     */
    int updateStatus(@Param("textTplId") Long textTplId, @Param("status") String status);

    /**
     * 物理删除模板（仅未被引用时调用）。
     *
     * @param textTplId 模板 ID
     * @return 影响行数
     */
    int deleteById(@Param("textTplId") Long textTplId);
}
