package com.ruoyi.gis.mapper;

import com.ruoyi.gis.domain.GisLayer;
import com.ruoyi.gis.domain.GisLayerCatalog;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 图层与目录 Mapper（PostgreSQL）。
 *
 * <p>依据：详细设计 §6.5（图层与目录接口）。所有方法由 Service 层
 * {@code @DataSource(SLAVE)} 切换数据源。</p>
 *
 * @author 项目实施组
 */
public interface GisLayerMapper {

    /**
     * 查询全部目录（前端一次拿全量树）。
     *
     * @return 目录列表
     */
    List<GisLayerCatalog> selectCatalogList();

    /**
     * 按 ID 查询目录。
     *
     * @param catalogId 目录 ID
     * @return 目录
     */
    GisLayerCatalog selectCatalogById(@Param("catalogId") Long catalogId);

    /**
     * 新增目录。
     *
     * @param catalog 目录
     * @return 影响行数
     */
    int insertCatalog(GisLayerCatalog catalog);

    /**
     * 修改目录。
     *
     * @param catalog 目录
     * @return 影响行数
     */
    int updateCatalog(GisLayerCatalog catalog);

    /**
     * 逻辑删除目录。
     *
     * @param catalogId 目录 ID
     * @return 影响行数
     */
    int deleteCatalogById(@Param("catalogId") Long catalogId);

    /**
     * 统计目录下图层数（删除前校验）。
     *
     * @param catalogId 目录 ID
     * @return 数量
     */
    int countLayerByCatalog(@Param("catalogId") Long catalogId);

    /**
     * 按目录编码查询目录（「默认目录」兜底用）。
     *
     * @param catalogCode 目录编码
     * @return 目录，不存在返回 null
     */
    GisLayerCatalog selectCatalogByCode(@Param("catalogCode") String catalogCode);

    /**
     * 批量更新图层排序（管理端拖拽后提交同目录内的最终顺序）。
     *
     * @param layerIds   图层 ID 数组
     * @param sortOrders 与 layerIds 等长的排序值数组
     * @return 影响行数
     */
    int updateLayerSort(@Param("layerIds") Long[] layerIds, @Param("sortOrders") Integer[] sortOrders);

    /**
     * 批量更新目录排序。
     *
     * @param catalogIds 目录 ID 数组
     * @param sortOrders 与 catalogIds 等长的排序值数组
     * @return 影响行数
     */
    int updateCatalogSort(@Param("catalogIds") Long[] catalogIds, @Param("sortOrders") Integer[] sortOrders);

    /**
     * 分页查询图层。
     *
     * @param catalogId 目录 ID（可选）
     * @param layerName 名称模糊（可选）
     * @param layerType 类型（可选）
     * @param status    状态（可选）
     * @return 图层列表
     */
    List<GisLayer> selectLayerList(@Param("catalogId") Long catalogId,
                                   @Param("layerName") String layerName,
                                   @Param("layerType") String layerType,
                                   @Param("status") String status);

    /**
     * 按 ID 查询图层。
     *
     * @param layerId 图层 ID
     * @return 图层
     */
    GisLayer selectLayerById(@Param("layerId") Long layerId);

    /**
     * 按编码查询图层。
     *
     * @param layerCode 图层编码
     * @return 图层
     */
    GisLayer selectLayerByCode(@Param("layerCode") String layerCode);

    /**
     * 新增图层。
     *
     * @param layer 图层
     * @return 影响行数
     */
    int insertLayer(GisLayer layer);

    /**
     * 修改图层。
     *
     * @param layer 图层
     * @return 影响行数
     */
    int updateLayer(GisLayer layer);

    /**
     * 逻辑删除图层。
     *
     * @param layerId 图层 ID
     * @return 影响行数
     */
    int deleteLayerById(@Param("layerId") Long layerId);

    /**
     * 更新图层状态（启用/停用）。
     *
     * @param layerId 图层 ID
     * @param status  状态
     * @return 影响行数
     */
    int updateLayerStatus(@Param("layerId") Long layerId, @Param("status") String status);

    /**
     * 查询图层当前有效发布记录（服务地址）。
     *
     * @param layerId 图层 ID
     * @return 服务地址列表
     */
    List<String> selectActiveServiceUrls(@Param("layerId") Long layerId);
}
