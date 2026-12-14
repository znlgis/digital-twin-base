package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgRoom;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 房间表 Mapper（emg.emg_room）。
 *
 * <p>依据：详设 V1.0 §5.8 关键 SQL 清单与 §6.3 会话接口。Mapper 只做 SQL，不做任何业务判断：
 * 状态迁移、权限、口令都在 service 层，这样换库或改索引时只需动 XML。</p>
 *
 * <p><b>为什么所有表名带 emg. 前缀</b>：slave 数据源的 JDBC URL 是
 * {@code currentSchema=public}（平台配置固定），若不显式写 schema，查询会落到 public
 * 并报「表不存在」。用全限定名比改数据源配置安全——改配置会影响平台自己的查询。</p>
 *
 * <p><b>为什么不返回 VO</b>：VO 是接口契约，会随前端需求变；Mapper 与表结构一一对应，
 * 二者混用会让一次前端字段调整牵动 SQL。</p>
 *
 * @author 项目实施组
 */
public interface EmgRoomMapper {

    /**
     * 插入房间，回填自增主键。
     *
     * @param room 房间实体，必需字段为空时由数据库约束报错
     * @return 影响行数
     */
    int insert(EmgRoom room);

    /**
     * 按房间号查询未删除的房间。
     *
     * @param roomNo 房间号
     * @return 房间实体；不存在或已逻辑删除返回 null
     */
    EmgRoom selectByRoomNo(@Param("roomNo") String roomNo);

    /**
     * 按主键查询未删除的房间。
     *
     * @param roomId 房间 ID
     * @return 房间实体；不存在或已逻辑删除返回 null
     */
    EmgRoom selectByRoomId(@Param("roomId") Long roomId);

    /**
     * 按主键更新可变字段（名称、模板、成员上限、到期时间、初始视图、修改时间）。
     *
     * <p>只更新非空字段，空值表示「本次不改」，因此无法用它把某个可空列清空——
     * 业务上没有「清空模板」的需求，将来若需要应新增显式方法而不是放宽这里的条件。</p>
     *
     * @param room 房间实体，必须带 roomId
     * @return 影响行数
     */
    int updateSelective(EmgRoom room);

    /**
     * 更新房间状态。
     *
     * @param roomId     房间 ID
     * @param status     目标状态（{@code EmgRoomStatus} 名称）
     * @param updateTime 修改时间
     * @return 影响行数
     */
    int updateStatus(@Param("roomId") Long roomId, @Param("status") String status,
                     @Param("updateTime") OffsetDateTime updateTime);

    /**
     * 更新房间口令哈希与盐（口令静默升级用）。
     *
     * <p>单独一个方法而不是并入 {@link #updateSelective}：口令列不接受「空值表示不改」的语义，
     * 若并入通用更新，一个漏传字段的调用就可能把口令清空。</p>
     *
     * @param roomId       房间 ID
     * @param passwordHash 新哈希
     * @param passwordSalt 新盐
     * @param updateTime   修改时间
     * @return 影响行数
     */
    int updatePassword(@Param("roomId") Long roomId, @Param("passwordHash") String passwordHash,
                       @Param("passwordSalt") String passwordSalt,
                       @Param("updateTime") OffsetDateTime updateTime);

    /**
     * 逻辑删除房间。
     *
     * @param roomId     房间 ID
     * @param updateTime 修改时间
     * @return 影响行数
     */
    int markDeleted(@Param("roomId") Long roomId, @Param("updateTime") OffsetDateTime updateTime);

    /**
     * 查询指定前缀下最大的房间号，用于生成 4 位序列。
     *
     * @param prefix 房间号前缀（事件类型编码 + 8 位日期）
     * @return 最大房间号；无记录返回 null
     */
    String selectMaxRoomNoByPrefix(@Param("prefix") String prefix);

    /**
     * 分页查询我参与的房间。
     *
     * <p>返回的 status 是「生效状态」：库内仍是 PENDING/OPEN 但已过 expire_at 的房间，
     * SQL 里用 CASE 直接算成 EXPIRED。放在 SQL 而不是 service 里逐行刷新，
     * 是为了避免列表页对最多 200 行逐条发 UPDATE。</p>
     *
     * @param userId   当前用户 ID
     * @param keyword  事件名模糊匹配，可空
     * @param status   生效状态过滤，可空
     * @param offset   偏移量
     * @param limit    每页条数
     * @return 房间列表，按创建时间倒序
     */
    List<EmgRoom> selectMyRoomPage(@Param("userId") Long userId, @Param("keyword") String keyword,
                                   @Param("status") String status, @Param("offset") int offset,
                                   @Param("limit") int limit);

    /**
     * 统计我参与的房间总数，条件与 {@link #selectMyRoomPage} 一致。
     *
     * @param userId  当前用户 ID
     * @param keyword 事件名模糊匹配，可空
     * @param status  生效状态过滤，可空
     * @return 总数
     */
    long countMyRoomPage(@Param("userId") Long userId, @Param("keyword") String keyword,
                         @Param("status") String status);

    /**
     * 批量把到期的房间置为 EXPIRED。
     *
     * <p>供 P5 的定时扫描调用；B0 也由读路径惰性触发单条过期，两条路径共用同一判定条件，
     * 避免「列表显示已过期、库里还是进行中」。</p>
     *
     * @param limit 单批条数，避免长事务（§8.1 单批 500）
     * @return 被置为 EXPIRED 的行数
     */
    int expireDueRooms(@Param("limit") int limit);
}
