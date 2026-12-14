package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgIconCatalog;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 图标分类树 Mapper（emg.emg_icon_catalog）。
 *
 * <p>依据：详设 §6.7 表 6-12（E501 分类树）与业务方案表 5-12。本批接口清单里没有
 * 「分类维护」端点（E501—E508 全部是图标与检索），分类由 E1_3 的种子数据与运维脚本维护。
 * 因此这里只保留读方法：没有写入入口时提供 insert/update 只会变成死代码，
 * 而「层级不超过三级、删除前须无图标与模板引用」两条约束在没有写入端点时也无处施加。
 * 后续若开放分类维护，再按需要补写方法并在服务层实现这两条约束。</p>
 *
 * @author 项目实施组
 */
public interface EmgIconCatalogMapper {

    /**
     * 查询启用中的分类（按父节点与排序号）。
     *
     * @return 分类列表，按 (parent_id, sort_no, category_id) 升序
     */
    List<EmgIconCatalog> selectEnabled();

    /**
     * 按主键查询分类（含停用）。
     *
     * @param categoryId 分类 ID
     * @return 分类；不存在返回 null
     */
    EmgIconCatalog selectById(@Param("categoryId") Long categoryId);

    /**
     * 按编码查询分类（批量导入按分类编码映射时使用）。
     *
     * @param categoryCode 分类编码
     * @return 分类；不存在返回 null
     */
    EmgIconCatalog selectByCode(@Param("categoryCode") String categoryCode);
}
