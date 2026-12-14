package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgScheme;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 方案 Mapper（emg.emg_scheme）。
 *
 * <p>依据：详设 §6.8 表 6-14/6-16、§5.8 S-07 与业务方案 §5.6。
 * 检索 SQL 刻意把「至少一个条件」的<em>强制</em>留在服务层：SQL 里若写成「无条件返回全部」，
 * 任何一次漏传条件都会退化为全表扫描，而这是 §6.8 明确禁止的（10 万方案下 P95 失控）。
 * 这里提供 {@link #countByConditions}，服务层先判条件再决定是否调用。</p>
 *
 * <p>可见性：{@code viewerId}/{@code viewerDeptId}/{@code mineOnly} 三个参数把
 * 「本人方案」与「共享给本人/本部门的方案」合并进同一条分页 SQL，
 * 避免「先查可见 ID 再 IN 查询」造成两段式分页错位。</p>
 *
 * @author 项目实施组
 */
public interface EmgSchemeMapper {

    /**
     * 插入方案并回填主键。
     *
     * @param scheme 方案实体
     * @return 影响行数
     */
    int insert(EmgScheme scheme);

    /**
     * 按主键查询未删除方案。
     *
     * @param schemeId 方案 ID
     * @return 方案；不存在或已删除返回 null
     */
    EmgScheme selectById(@Param("schemeId") Long schemeId);

    /**
     * 按来源房间查询未删除方案（归档时复用同房间同名的方案）。
     *
     * @param roomId     来源房间 ID
     * @param schemeName 方案名称
     * @param createdBy  创建人
     * @return 方案；不存在返回 null
     */
    EmgScheme selectByRoomAndName(@Param("roomId") Long roomId, @Param("schemeName") String schemeName,
                                  @Param("createdBy") Long createdBy);

    /**
     * 按来源房间查询最近创建的未删除方案（回放首帧选快照用）。
     *
     * @param roomId 来源房间 ID
     * @return 方案；不存在返回 null
     */
    EmgScheme selectLatestByRoom(@Param("roomId") Long roomId);

    /**
     * 查询指定前缀下最大的方案编号（生成 4 位序列）。
     *
     * @param prefix 方案编号前缀（SC + 事件类型 + 8 位日期）
     * @return 最大编号；无记录返回 null
     */
    String selectMaxSchemeNoByPrefix(@Param("prefix") String prefix);

    /**
     * 更新方案元数据与当前版本（名称、事件类型、区划、描述、状态、当前版本、修改时间）。
     *
     * @param scheme 方案实体，必须带 schemeId
     * @return 影响行数
     */
    int updateSelective(EmgScheme scheme);

    /**
     * 记录发布人与发布时间并置状态。
     *
     * @param schemeId    方案 ID
     * @param publisherId 发布人
     * @param publishTime 发布时间
     * @param status      目标状态
     * @return 影响行数
     */
    int updatePublish(@Param("schemeId") Long schemeId, @Param("publisherId") Long publisherId,
                      @Param("publishTime") OffsetDateTime publishTime, @Param("status") String status);

    /**
     * 更新方案状态。
     *
     * @param schemeId   方案 ID
     * @param status     目标状态
     * @param updateTime 修改时间
     * @return 影响行数
     */
    int updateStatus(@Param("schemeId") Long schemeId, @Param("status") String status,
                     @Param("updateTime") OffsetDateTime updateTime);

    /**
     * 写入物化状态（失败时保留可重试标记与原因）。
     *
     * @param schemeId  方案 ID
     * @param status    NONE/SUCCESS/FAILED
     * @param layerId   物化图层 ID，可空
     * @param note      失败原因摘要，可空
     * @param updateTime 尝试时间
     * @return 影响行数
     */
    int updateMaterialize(@Param("schemeId") Long schemeId, @Param("status") String status,
                          @Param("layerId") Long layerId, @Param("note") String note,
                          @Param("updateTime") OffsetDateTime updateTime);

    /**
     * 逻辑删除方案。
     *
     * @param schemeId   方案 ID
     * @param updateTime 修改时间
     * @return 影响行数
     */
    int markDeleted(@Param("schemeId") Long schemeId, @Param("updateTime") OffsetDateTime updateTime);

    /**
     * 方案检索（E708）。
     *
     * @param schemeName  名称模糊匹配（前缀），可空
     * @param eventType   事件类型等值，可空
     * @param regionCode  区划码前缀，可空
     * @param statuses    状态多选，可空
     * @param beginTime   创建时间下界（含），可空
     * @param endTime     创建时间上界（含），可空
     * @param createdBy   创建人等值，可空
     * @param viewerId    查看者用户 ID（本人或共享给本人）
     * @param viewerDeptId 查看者部门 ID（共享给本部门），可空
     * @param mineOnly    仅看本人
     * @param offset      偏移量
     * @param limit       每页条数
     * @return 方案列表，按创建时间倒序
     */
    List<EmgScheme> selectPage(@Param("schemeName") String schemeName, @Param("eventType") String eventType,
                               @Param("regionCode") String regionCode, @Param("statuses") List<String> statuses,
                               @Param("beginTime") OffsetDateTime beginTime,
                               @Param("endTime") OffsetDateTime endTime,
                               @Param("createdBy") Long createdBy, @Param("viewerId") Long viewerId,
                               @Param("viewerDeptId") Long viewerDeptId, @Param("mineOnly") boolean mineOnly,
                               @Param("offset") int offset, @Param("limit") int limit);

    /**
     * 方案检索计数（E708），条件与 {@link #selectPage} 一致。
     *
     * @param schemeName  名称
     * @param eventType   事件类型
     * @param regionCode  区划
     * @param statuses    状态
     * @param beginTime   起始时间
     * @param endTime     结束时间
     * @param createdBy   创建人
     * @param viewerId    查看者
     * @param viewerDeptId 查看者部门
     * @param mineOnly    仅看本人
     * @return 命中总数
     */
    long countPage(@Param("schemeName") String schemeName, @Param("eventType") String eventType,
                   @Param("regionCode") String regionCode, @Param("statuses") List<String> statuses,
                   @Param("beginTime") OffsetDateTime beginTime, @Param("endTime") OffsetDateTime endTime,
                   @Param("createdBy") Long createdBy, @Param("viewerId") Long viewerId,
                   @Param("viewerDeptId") Long viewerDeptId, @Param("mineOnly") boolean mineOnly);
}
