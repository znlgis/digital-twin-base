package com.ruoyi.gis.mapper;

import com.ruoyi.gis.domain.GisLayerPublish;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 服务发布记录 Mapper（PostgreSQL，表 gis_layer_publish）。
 *
 * <p>依据：详细设计 §6.3.9。写入方是 MVT/三维发布任务，读取方是 API-111 发布记录列表。</p>
 *
 * @author 项目实施组
 */
public interface GisLayerPublishMapper {

    /**
     * 按图层查询发布记录（时间倒序）。
     *
     * @param layerId 图层 ID
     * @return 发布记录列表，无记录返回空集合
     */
    List<GisLayerPublish> selectByLayerId(@Param("layerId") Long layerId);

    /**
     * 新增发布记录。
     *
     * @param publish 发布记录
     * @return 影响行数
     */
    int insertPublish(GisLayerPublish publish);

    /**
     * 下线某图层的当前有效记录（置 offline_time 与状态 2）。
     *
     * @param layerId 图层 ID
     * @return 影响行数
     */
    int offlineActive(@Param("layerId") Long layerId);
}
