package com.ruoyi.gis.mapper;

import com.ruoyi.gis.domain.GisBasemap;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 底图 Mapper（PostgreSQL）。
 *
 * @author 项目实施组
 */
public interface GisBasemapMapper {

    /**
     * 查询底图列表（门户只取启用项，管理端取全部）。
     *
     * @param onlyEnabled true 时只返回 status='0' 的记录
     * @return 底图列表
     */
    List<GisBasemap> selectBasemapList(@Param("onlyEnabled") boolean onlyEnabled);

    /**
     * 按 ID 查询底图。
     *
     * @param basemapId 底图 ID
     * @return 底图
     */
    GisBasemap selectBasemapById(@Param("basemapId") Long basemapId);

    /**
     * 查询默认底图（is_default='1'）。
     *
     * @return 默认底图，没有则 null
     */
    GisBasemap selectDefaultBasemap();

    /**
     * 新增底图。
     *
     * @param basemap 底图
     * @return 影响行数
     */
    int insertBasemap(GisBasemap basemap);

    /**
     * 修改底图。
     *
     * @param basemap 底图
     * @return 影响行数
     */
    int updateBasemap(GisBasemap basemap);

    /**
     * 逻辑删除底图。
     *
     * @param basemapId 底图 ID
     * @return 影响行数
     */
    int deleteBasemapById(@Param("basemapId") Long basemapId);

    /**
     * 清除全部默认标记（设新默认前调用，保证唯一）。
     *
     * @return 影响行数
     */
    int clearDefaultBasemap();
}
