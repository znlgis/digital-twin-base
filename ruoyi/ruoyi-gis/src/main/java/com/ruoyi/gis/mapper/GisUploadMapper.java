package com.ruoyi.gis.mapper;

import com.ruoyi.gis.domain.GisDataAsset;
import com.ruoyi.gis.domain.GisUploadChunk;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 上传与资产 Mapper（PostgreSQL）。
 *
 * <p>依据：详细设计 §6.6。所有方法由 Service 层 {@code @DataSource(SLAVE)} 切换。</p>
 *
 * @author 项目实施组
 */
public interface GisUploadMapper {

    /**
     * 按 MD5 查询已存在的资产（同一文件不重复存储）。
     *
     * @param fileMd5 MD5
     * @return 资产；不存在返回 null
     */
    GisDataAsset selectAssetByMd5(@Param("fileMd5") String fileMd5);

    /**
     * 新增资产。
     *
     * @param asset 资产
     * @return 影响行数
     */
    int insertAsset(GisDataAsset asset);

    /**
     * 回填资产的存储路径（插入时先占位拿自增 ID，落盘后回填）。
     *
     * @param asset 资产（只需 assetId + storagePath，可选 fileSize/fileMd5）
     * @return 影响行数
     */
    int updateAssetStorage(GisDataAsset asset);

    /**
     * 按 ID 查询资产。
     *
     * @param assetId 资产 ID
     * @return 资产
     */
    GisDataAsset selectAssetById(@Param("assetId") Long assetId);

    /**
     * 分页查询资产（API-205）。
     *
     * @param assetName 名称模糊，可空
     * @param assetType 类型，可空
     * @param offset    偏移
     * @param limit     条数
     * @return 资产列表
     */
    List<GisDataAsset> selectAssetPage(@Param("assetName") String assetName,
                                       @Param("assetType") String assetType,
                                       @Param("offset") int offset,
                                       @Param("limit") int limit);

    /**
     * 统计资产数（API-205 分页总数）。
     *
     * @param assetName 名称模糊，可空
     * @param assetType 类型，可空
     * @return 总数
     */
    long countAsset(@Param("assetName") String assetName,
                    @Param("assetType") String assetType);

    /**
     * 逻辑删除资产（API-207）。
     *
     * @param assetId 资产 ID
     * @return 影响行数
     */
    int deleteAssetById(@Param("assetId") Long assetId);

    /**
     * 按 uploadId 查询分片会话。
     *
     * @param uploadId 上传 ID
     * @return 会话
     */
    GisUploadChunk selectChunkById(@Param("uploadId") String uploadId);

    /**
     * 新增分片会话。
     *
     * @param chunk 会话
     * @return 影响行数
     */
    int insertChunk(GisUploadChunk chunk);

    /**
     * 更新分片会话（位图、已完成数、状态）。
     *
     * @param chunk 会话
     * @return 影响行数
     */
    int updateChunk(GisUploadChunk chunk);

    /**
     * 合并后标记会话 DONE。
     *
     * @param uploadId 上传 ID
     * @param status   状态
     * @param assetId  资产 ID（写入 storagePath 便于追溯）
     * @return 影响行数
     */
    int finishChunk(@Param("uploadId") String uploadId,
                    @Param("status") String status,
                    @Param("storagePath") String storagePath);
}