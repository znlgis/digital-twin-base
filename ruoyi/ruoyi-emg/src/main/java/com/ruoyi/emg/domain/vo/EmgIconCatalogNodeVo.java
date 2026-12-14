package com.ruoyi.emg.domain.vo;

import java.util.List;

/**
 * 图标分类树节点（E501）。
 *
 * <p>children 用 List 而不是左右值/路径枚举：分类层级不超过三级（§5.8），
 * 一次全量查询后在内存里组树是 O(n)，比递归查库少两次往返，
 * 也让「分类树」只依赖一个 Mapper 方法。</p>
 *
 * @param categoryId   分类 ID
 * @param parentId     父分类 ID，可空
 * @param categoryName 分类名称
 * @param categoryCode 分类编码
 * @param sortNo       排序号
 * @param status       状态
 * @param children     子分类
 * @author 项目实施组
 */
public record EmgIconCatalogNodeVo(Long categoryId, Long parentId, String categoryName,
                                   String categoryCode, Integer sortNo, String status,
                                   List<EmgIconCatalogNodeVo> children) {
}
