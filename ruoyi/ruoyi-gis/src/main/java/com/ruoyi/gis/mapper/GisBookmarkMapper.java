package com.ruoyi.gis.mapper;

import com.ruoyi.gis.domain.GisBookmark;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 书签 Mapper（API-601 ~ API-605）。
 *
 * <p>依据：详细设计 §6.10。数据权限按 scope_type + owner_id/dept_id 过滤。</p>
 *
 * @author 项目实施组
 */
public interface GisBookmarkMapper {

    /**
     * 分页查询书签（按可见范围过滤）。
     *
     * @param userId   当前用户
     * @param deptId   当前部门
     * @param offset   偏移
     * @param limit    条数
     * @return 书签列表
     */
    List<GisBookmark> selectBookmarkPage(@Param("userId") Long userId,
                                         @Param("deptId") Long deptId,
                                         @Param("offset") int offset,
                                         @Param("limit") int limit);

    /**
     * 统计可见书签数。
     *
     * @param userId 当前用户
     * @param deptId 当前部门
     * @return 总数
     */
    int countBookmark(@Param("userId") Long userId, @Param("deptId") Long deptId);

    /**
     * 按 ID 查询。
     *
     * @param bookmarkId 书签 ID
     * @return 书签
     */
    GisBookmark selectBookmarkById(@Param("bookmarkId") Long bookmarkId);

    /**
     * 新增书签。
     *
     * @param bookmark 书签
     * @return 影响行数
     */
    int insertBookmark(GisBookmark bookmark);

    /**
     * 修改书签。
     *
     * @param bookmark 书签
     * @return 影响行数
     */
    int updateBookmark(GisBookmark bookmark);

    /**
     * 逻辑删除书签。
     *
     * @param bookmarkId 书签 ID
     * @param ownerId    所有者（只能删自己的，除非有管理权限）
     * @return 影响行数
     */
    int deleteBookmark(@Param("bookmarkId") Long bookmarkId, @Param("ownerId") Long ownerId);
}
