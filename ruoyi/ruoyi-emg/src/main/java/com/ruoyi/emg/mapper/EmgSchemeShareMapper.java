package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgSchemeShare;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 方案共享 Mapper（emg.emg_scheme_share）。
 *
 * <p>依据：详设 §6.8（E706/E707）、业务方案 §5.6 表 5-10 与表 6-16。
 * 重复共享同一目标时更新原记录（service 先查后改），库层的部分唯一索引
 * uk_emg_share_active 是并发下的最终防线。</p>
 *
 * <p>「立即不可见」的口径：撤销只置 revoked=true，所有可见性判定都带
 * {@code revoked = false AND (expire_at IS NULL OR expire_at > now())}，
 * 因此撤销与到期在下一次查询即刻生效，不需要缓存失效。</p>
 *
 * @author 项目实施组
 */
public interface EmgSchemeShareMapper {

    /**
     * 插入共享记录并回填主键。
     *
     * @param share 共享实体
     * @return 影响行数
     */
    int insert(EmgSchemeShare share);

    /**
     * 按主键查询共享记录（含已撤销）。
     *
     * @param shareId 共享 ID
     * @return 共享记录；不存在返回 null
     */
    EmgSchemeShare selectById(@Param("shareId") Long shareId);

    /**
     * 查询方案下全部共享记录（含已撤销，供撤销页与审计回看）。
     *
     * @param schemeId 方案 ID
     * @return 共享列表，按共享时间倒序
     */
    List<EmgSchemeShare> selectByScheme(@Param("schemeId") Long schemeId);

    /**
     * 查询方案对指定目标的有效共享（重复共享更新原记录的依据）。
     *
     * @param schemeId   方案 ID
     * @param versionId  版本 ID
     * @param targetType 目标类型
     * @param targetId   目标 ID
     * @return 共享记录；无有效记录返回 null
     */
    EmgSchemeShare selectActive(@Param("schemeId") Long schemeId, @Param("versionId") Long versionId,
                                @Param("targetType") String targetType, @Param("targetId") Long targetId);

    /**
     * 统计方案的有效共享数（删除保护 6026）。
     *
     * @param schemeId 方案 ID
     * @return 有效共享数（未撤销且未到期）
     */
    long countActiveByScheme(@Param("schemeId") Long schemeId);

    /**
     * 撤销共享（置 revoked 与 revoke_time）。
     *
     * @param shareId    共享 ID
     * @param revokeTime 撤销时间
     * @param revokedBy  （占位）撤销人，写审计用；本表无撤销人列
     * @return 影响行数
     */
    int revoke(@Param("shareId") Long shareId, @Param("revokeTime") OffsetDateTime revokeTime);

    /**
     * 刷新重复共享记录（时间、到期时间、权限）。
     *
     * @param shareId   共享 ID
     * @param shareTime 新的共享时间
     * @param expireAt  新的到期时间，可空
     * @param sharedBy  操作人
     * @return 影响行数
     */
    int refresh(@Param("shareId") Long shareId, @Param("shareTime") OffsetDateTime shareTime,
                @Param("expireAt") OffsetDateTime expireAt, @Param("sharedBy") Long sharedBy);
}
