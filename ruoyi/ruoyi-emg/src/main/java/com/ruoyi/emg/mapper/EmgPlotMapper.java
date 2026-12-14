package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgPlot;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/**
 * 标绘图形 Mapper（emg.emg_plot）。
 *
 * <p>依据：详设 V1.0 §5.4 代码 5-2、§6.5 表 6-8/6-9 与 §8.4 冲突处理。几何一律在 SQL 里
 * 与 PostGIS 转换（写 ST_GeomFromGeoJSON、读 ST_AsGeoJSON），Java 侧只传 GeoJSON 文本：
 * 这样 4490 坐标系只有一个事实源（数据库列的 SRID），业务代码里没有机会做隐式坐标转换。</p>
 *
 * <p><b>为什么更新语句把版本号写进 WHERE</b>：乐观锁有两种写法——先 SELECT 比较再 UPDATE，
 * 与把比较条件放进 UPDATE。前者在「比较完到更新前」有窗口，两个请求可能都通过比较；
 * 后者由数据库的单语句原子性保证「比较与更新同时发生」，返回 0 行就是真的冲突。
 * 服务层仍会先读一次图形（需要 6013 返回最新内容、也要做权限判定），
 * 但正确性不依赖那次读取。</p>
 *
 * <p><b>为什么查询带 viewer 条件</b>：图形级权限（PUBLIC/DEPT/CUSTOM）必须在分页 SQL 里过滤，
 * 否则一页 200 行里被过滤掉几行，前端会看到「这页只有 183 条但 hasMore=true」，
 * 误以为数据丢失。把可见性放进 SQL 后，每页都是满的，键集游标也只在可见集合上推进。</p>
 *
 * @author 项目实施组
 */
public interface EmgPlotMapper {

    /**
     * 插入图形。
     *
     * @param plot 图形实体，geom/style 必须是合法 JSON 文本
     * @return 影响行数
     */
    int insert(EmgPlot plot);

    /**
     * 按房间与主键查询未删除图形。
     *
     * @param roomId 房间 ID
     * @param plotId 图形 UUID
     * @return 图形；不存在或已删除返回 null
     */
    EmgPlot selectByRoomAndPlot(@Param("roomId") Long roomId, @Param("plotId") UUID plotId);

    /**
     * 键集分页查询可见图形。
     *
     * @param roomId       房间 ID
     * @param lastZindex   游标层级，首页为空
     * @param lastPlotId   游标主键（字符串，SQL 内转 uuid），首页为空
     * @param bbox         四至过滤 [minX,minY,maxX,maxY]（4490），可空
     * @param viewerId     查看者用户 ID
     * @param viewerDeptId 查看者部门 ID（来自成员快照），可空
     * @param viewerIsOwner 查看者是否房主；房主可见全部图形（房间级兜底角色）
     * @param limit        最多返回条数（调用方传 pageSize+1 用于判断 hasMore）
     * @return 图形列表，按 (zindex, plot_id) 升序
     */
    List<EmgPlot> selectKeysetPage(@Param("roomId") Long roomId,
                                   @Param("lastZindex") Integer lastZindex,
                                   @Param("lastPlotId") String lastPlotId,
                                   @Param("bbox") List<Double> bbox,
                                   @Param("viewerId") Long viewerId,
                                   @Param("viewerDeptId") Long viewerDeptId,
                                   @Param("viewerIsOwner") boolean viewerIsOwner,
                                   @Param("limit") int limit);

    /**
     * 按房间与一批主键查询未删除图形（批量授权、批量层级使用）。
     *
     * @param roomId  房间 ID
     * @param plotIds 图形 UUID 列表，不能为空
     * @return 图形列表；不存在的会被自然跳过
     */
    List<EmgPlot> selectByRoomAndPlots(@Param("roomId") Long roomId, @Param("plotIds") List<UUID> plotIds);

    /**
     * 查询房间内未删除图形数。
     *
     * <p>用于 5000 上限（6014）与 ROOM_STATE 的 plotCount。</p>
     *
     * @param roomId 房间 ID
     * @return 图形数
     */
    long countActiveByRoom(@Param("roomId") Long roomId);

    /**
     * 按版本号条件更新图形内容（类型、几何、样式、图标、文本、卡片模板、层级、权限作用域）。
     *
     * @param plot            新值载体，必须带 plotId 与 roomId
     * @param expectedVersion 期望版本号
     * @return 影响行数；0 表示版本冲突或图形已删除
     */
    int updateContentSelective(@Param("plot") EmgPlot plot, @Param("expectedVersion") int expectedVersion);

    /**
     * 更新锁定标记。
     *
     * @param roomId 房间 ID
     * @param plotId 图形 UUID
     * @param locked 目标状态
     * @return 影响行数
     */
    int updateLocked(@Param("roomId") Long roomId, @Param("plotId") UUID plotId,
                     @Param("locked") boolean locked);

    /**
     * 更新单条图形的层级。
     *
     * @param roomId 房间 ID
     * @param plotId 图形 UUID
     * @param zindex 目标层级
     * @return 影响行数
     */
    int updateZindex(@Param("roomId") Long roomId, @Param("plotId") UUID plotId,
                     @Param("zindex") int zindex);

    /**
     * 逻辑删除图形。
     *
     * @param roomId 房间 ID
     * @param plotId 图形 UUID
     * @return 影响行数；0 表示不存在或已删除
     */
    int markDeleted(@Param("roomId") Long roomId, @Param("plotId") UUID plotId);

    /**
     * 查询房间内对指定查看者可见的全部图形（导出用）。
     *
     * @param roomId       房间 ID
     * @param viewerId     查看者用户 ID
     * @param viewerDeptId 查看者部门 ID，可空
     * @param viewerIsOwner 查看者是否房主
     * @return 图形列表，按 (zindex, plot_id) 升序
     */
    List<EmgPlot> selectVisibleByRoom(@Param("roomId") Long roomId, @Param("viewerId") Long viewerId,
                                      @Param("viewerDeptId") Long viewerDeptId,
                                      @Param("viewerIsOwner") boolean viewerIsOwner);

    /**
     * 查询一批图形中在库内已存在（含已逻辑删除）的主键。
     *
     * <p>导入与新增前用它做一次批量判重：逐条 SELECT 会把一次导入变成 N 次往返，
     * 而唯一约束冲突在 PostgreSQL 里会中止整个事务（不是只回滚该语句），
     * 无法「捕获异常继续下一条」。</p>
     *
     * @param roomId  房间 ID
     * @param plotIds 图形 UUID 列表，不能为空
     * @return 已存在的主键列表
     */
    List<UUID> selectExistingPlotIds(@Param("roomId") Long roomId, @Param("plotIds") List<UUID> plotIds);
}