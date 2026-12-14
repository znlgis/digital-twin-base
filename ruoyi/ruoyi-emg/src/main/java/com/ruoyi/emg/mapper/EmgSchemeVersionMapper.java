package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgSchemeVersion;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 方案版本 Mapper（emg.emg_scheme_version）。
 *
 * <p>依据：详设 §6.8（E702—E704、E711/E712）、§5.8 S-08 与业务方案表 6-15。
 * 版本表是「只增不改」的表：本接口只提供快照文件状态回填（异步上传结果）
 * 与 is_published 标记两处更新，版本正文一律不提供更新方法——
 * 用「接口上没有这个方法」代替「代码里记得别改」，是让不可变性可被审查的最简手段。</p>
 *
 * @author 项目实施组
 */
public interface EmgSchemeVersionMapper {

    /**
     * 插入版本并回填主键。
     *
     * @param version 版本实体
     * @return 影响行数
     */
    int insert(EmgSchemeVersion version);

    /**
     * 按主键查询版本（含快照正文）。
     *
     * @param versionId 版本 ID
     * @return 版本；不存在返回 null
     */
    EmgSchemeVersion selectById(@Param("versionId") Long versionId);

    /**
     * 按方案与版本号查询版本（含快照正文）。
     *
     * @param schemeId  方案 ID
     * @param versionNo 版本号
     * @return 版本；不存在返回 null
     */
    EmgSchemeVersion selectBySchemeAndNo(@Param("schemeId") Long schemeId,
                                        @Param("versionNo") Integer versionNo);

    /**
     * 查询方案版本列表（不含快照正文，列表页不取大字段）。
     *
     * @param schemeId 方案 ID
     * @return 版本列表，按版本号倒序
     */
    List<EmgSchemeVersion> selectListByScheme(@Param("schemeId") Long schemeId);

    /**
     * 查询方案内最大版本号。
     *
     * @param schemeId 方案 ID
     * @return 最大版本号；无版本返回 0
     */
    int selectMaxVersionNo(@Param("schemeId") Long schemeId);

    /**
     * 选出「不晚于给定序号」的最近版本快照（回放首帧）。
     *
     * <p>先按 snapshot_seq 找；快照序号为空的历史版本（早期归档）按版本号倒序兜底，
     * 否则一个没有 seq 的版本会让首帧永远为空图。</p>
     *
     * @param schemeId 方案 ID
     * @param fromSeq  回放起点序号（不含）
     * @return 版本（含快照正文）；没有可用快照返回 null
     */
    EmgSchemeVersion selectSnapshotForReplay(@Param("schemeId") Long schemeId,
                                             @Param("fromSeq") long fromSeq);

    /**
     * 回填快照文件的路径、体积与状态（异步上传完成或失败时调用）。
     *
     * @param versionId      版本 ID
     * @param snapshotPath   对象存储路径，可空
     * @param snapshotSize   字节数，可空
     * @param snapshotStatus PENDING/READY/FAILED
     * @return 影响行数
     */
    int updateSnapshotFile(@Param("versionId") Long versionId, @Param("snapshotPath") String snapshotPath,
                           @Param("snapshotSize") Long snapshotSize,
                           @Param("snapshotStatus") String snapshotStatus);

    /**
     * 标记版本已发布（发布时只标记当前版本）。
     *
     * @param schemeId  方案 ID
     * @param versionNo 版本号
     * @return 影响行数
     */
    int markPublished(@Param("schemeId") Long schemeId, @Param("versionNo") Integer versionNo);

    /**
     * 统计方案版本数（发布前「至少一个版本」的判定）。
     *
     * @param schemeId 方案 ID
     * @return 版本数
     */
    long countByScheme(@Param("schemeId") Long schemeId);
}
