package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgIcon;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 图标 Mapper（emg.emg_icon）。
 *
 * <p>依据：详设 §6.7 表 6-12（E502/E505/E506/E507/E508）与 §5.8 S-10。
 * 检索与分页把可见性条件放进 SQL：个人图标只对属主可见（本表没有部门列，
 * 取更严格的「仅属主」口径，见 {@code EmgIconServiceImpl} 类注释），
 * 若放在 Java 侧过滤，分页会出现「本页不满但 hasMore=true」的错觉。</p>
 *
 * @author 项目实施组
 */
public interface EmgIconMapper {

    /**
     * 插入图标，回填主键。
     *
     * @param icon 图标实体
     * @return 影响行数
     */
    int insert(EmgIcon icon);

    /**
     * 更新图标元数据（名称、编码、分类、关键词、宽高、状态）。
     *
     * <p>只更新非空字段；文件内容（svg_text / asset_id）不在此列——替换文件会改变
     * 已落图图标的视觉表现，必须走「新建图标 + 迁移引用」，这是业务方案 §5.8
     * 「图标配有标准化名称与统一视觉样式」的隐含要求。</p>
     *
     * @param icon 图标实体，必须带 iconId
     * @return 影响行数
     */
    int updateSelective(EmgIcon icon);

    /**
     * 按主键查询未删除图标。
     *
     * @param iconId 图标 ID
     * @return 图标；不存在或已删除返回 null
     */
    EmgIcon selectById(@Param("iconId") Long iconId);

    /**
     * 按编码查询未删除图标。
     *
     * @param iconCode 图标编码
     * @return 图标；不存在返回 null
     */
    EmgIcon selectByCode(@Param("iconCode") String iconCode);

    /**
     * 分页查询可见图标。
     *
     * @param categoryId 分类筛选，可空（含子分类由服务层决定是否展开）
     * @param keyword    名称/编码/关键词模糊匹配，可空
     * @param viewerId   查看者用户 ID；个人图标仅属主可见
     * @param status     状态筛选，可空
     * @param offset     偏移量
     * @param limit      每页条数
     * @return 图标列表，按 (sort 隐含分类序, use_count desc, icon_id)
     */
    List<EmgIcon> selectPage(@Param("categoryId") Long categoryId, @Param("keyword") String keyword,
                             @Param("viewerId") Long viewerId, @Param("status") String status,
                             @Param("offset") int offset, @Param("limit") int limit);

    /**
     * 统计可见图标总数，条件与 {@link #selectPage} 一致。
     *
     * @param categoryId 分类筛选
     * @param keyword    关键词
     * @param viewerId   查看者
     * @param status     状态
     * @return 总数
     */
    long countPage(@Param("categoryId") Long categoryId, @Param("keyword") String keyword,
                   @Param("viewerId") Long viewerId, @Param("status") String status);

    /**
     * 统计被图形引用的次数（删除保护，6022）。
     *
     * @param iconId 图标 ID
     * @return 引用数（含逻辑删除的图形：已删除图形的历史留痕仍引用该图标）
     */
    long countReferencedByPlot(@Param("iconId") Long iconId);

    /**
     * 统计同分类下同名图标数（业务方案 §5.8「同一分类下名称不可重复」）。
     *
     * @param categoryId 分类 ID
     * @param iconName   图标名称
     * @param excludeId  排除的图标 ID（更新时排除自身），可空
     * @return 命中数
     */
    long countSameName(@Param("categoryId") Long categoryId, @Param("iconName") String iconName,
                       @Param("excludeId") Long excludeId);

    /**
     * 累加引用次数（落图时调用，供「最近使用」排序）。
     *
     * @param iconId 图标 ID
     * @return 影响行数
     */
    int increaseUseCount(@Param("iconId") Long iconId);

    /**
     * 更新状态（停用/启用）。
     *
     * @param iconId 图标 ID
     * @param status ON/OFF
     * @return 影响行数
     */
    int updateStatus(@Param("iconId") Long iconId, @Param("status") String status);

    /**
     * 逻辑删除图标。
     *
     * @param iconId 图标 ID
     * @return 影响行数
     */
    int markDeleted(@Param("iconId") Long iconId);
}
