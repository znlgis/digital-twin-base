package com.ruoyi.gis.mapper;

import com.ruoyi.gis.domain.GisLayerPermission;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 图层权限 Mapper（§5.3.6）。
 *
 * @author 项目实施组
 */
public interface GisLayerPermissionMapper {

    /**
     * 查询某图层的全部授权记录。
     *
     * @param layerId 图层 ID
     * @return 授权列表
     */
    List<GisLayerPermission> selectByLayer(@Param("layerId") Long layerId);

    /**
     * 查询用户对某图层的最大权限级别。
     *
     * <p>按 USER / ROLE / DEPT 三类主体取并集，返回最高级别
     * （MANAGE > EDIT > READ）。</p>
     *
     * @param layerId  图层 ID
     * @param userId   用户 ID
     * @param roleIds  角色 ID 列表（可为空）
     * @param deptId   部门 ID
     * @return 最高权限级别；无授权返回 null
     */
    String selectMaxPermLevel(@Param("layerId") Long layerId,
                              @Param("userId") Long userId,
                              @Param("roleIds") List<Long> roleIds,
                              @Param("deptId") Long deptId);

    /**
     * 新增授权。
     *
     * @param perm 授权
     * @return 影响行数
     */
    int insertPermission(GisLayerPermission perm);

    /**
     * 删除授权。
     *
     * @param permId 授权 ID
     * @return 影响行数
     */
    int deletePermission(@Param("permId") Long permId);

    /**
     * 查询用户可见的图层 ID 列表（用于图层树过滤）。
     *
     * @param userId  用户 ID
     * @param roleIds 角色 ID 列表
     * @param deptId  部门 ID
     * @param isAdmin 是否管理员（true 表示不过滤）
     * @return 可见图层 ID；管理员返回 null 表示不限制
     */
    List<Long> selectVisibleLayerIds(@Param("userId") Long userId,
                                     @Param("roleIds") List<Long> roleIds,
                                     @Param("deptId") Long deptId,
                                     @Param("isAdmin") boolean isAdmin);
}
