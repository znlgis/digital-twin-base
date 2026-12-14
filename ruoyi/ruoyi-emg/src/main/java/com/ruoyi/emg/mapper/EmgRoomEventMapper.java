package com.ruoyi.emg.mapper;

import com.ruoyi.emg.domain.entity.EmgPlotLog;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 房间事件流 Mapper（emg.emg_plot_log）。
 *
 * <p>依据：详设 V1.0 §5.5（留痕即回放数据源）与 §6.10 补拉接口。B0 用这张表承载
 * 房间级事件（成员与房间操作也写入，plot_id 为空），P3 标绘域直接复用同一张表与同一序号。</p>
 *
 * <p><b>为什么不新建事件表</b>：详设已经明确「留痕表是回放与审计的依据」「序号与实时消息同源」；
 * 另建事件表会立刻产生「实时事件」与「留痕」两个序号源，补拉与回放对不齐。</p>
 *
 * <p><b>P3 为什么扩展而不是另建读取 Mapper</b>：留痕的写入入口（{@code EmgRoomEventService.append}）
 * 与读取入口必须是同一张表的同一份字段映射；另建一个「留痕查询 Mapper」会让 resultMap
 * 出现两份，将来加字段时容易只改一处。因此 E801—E806 的查询方法直接追加在本接口上。</p>
 *
 * @author 项目实施组
 */
public interface EmgRoomEventMapper {

    /**
     * 追加一条留痕事件。
     *
     * @param log 留痕实体
     * @return 影响行数
     */
    int insert(EmgPlotLog log);

    /**
     * 查询房间当前最大序号。
     *
     * <p>房间还没有事件时返回 0（SQL 用 coalesce）。序号分配器用它做首次播种：
     * Redis 被清空后 INCR 会从 1 重新开始，若不与库内最大序号对齐，
     * 唯一索引 uk_emg_plot_log_seq 会立刻冲突。</p>
     *
     * @param roomId 房间 ID
     * @return 最大序号，无事件返回 0
     */
    long selectMaxSeq(@Param("roomId") Long roomId);

    /**
     * 按序号区间查询事件（补拉）。
     *
     * @param roomId   房间 ID
     * @param afterSeq 起始序号（不含）
     * @param limit    最多返回条数
     * @return 事件列表，按 seq_no 升序；无数据返回空集合
     */
    List<EmgPlotLog> selectAfterSeq(@Param("roomId") Long roomId, @Param("afterSeq") long afterSeq,
                                    @Param("limit") int limit);

    /**
     * 留痕分页查询（E801）。
     *
     * <p>只查列表需要的列，不取前后快照：一页 200 行带 jsonb 快照会让响应膨胀一个数量级，
     * 而时间轴只展示摘要。需要快照走 {@link #selectByLogId}。</p>
     *
     * @param roomId     房间 ID
     * @param operatorId 操作人筛选，可空
     * @param opType     操作类型筛选，可空
     * @param beginTime  起始时间（含），可空
     * @param endTime    结束时间（含），可空
     * @param offset     偏移量
     * @param limit      每页条数
     * @return 留痕列表，按序号倒序（最新在前）
     */
    List<EmgPlotLog> selectLogPage(@Param("roomId") Long roomId, @Param("operatorId") Long operatorId,
                                   @Param("opType") String opType,
                                   @Param("beginTime") OffsetDateTime beginTime,
                                   @Param("endTime") OffsetDateTime endTime,
                                   @Param("offset") int offset, @Param("limit") int limit);

    /**
     * 留痕分页计数（E801），条件与 {@link #selectLogPage} 一致。
     *
     * @param roomId     房间 ID
     * @param operatorId 操作人筛选，可空
     * @param opType     操作类型筛选，可空
     * @param beginTime  起始时间，可空
     * @param endTime    结束时间，可空
     * @return 命中总数
     */
    long countLogPage(@Param("roomId") Long roomId, @Param("operatorId") Long operatorId,
                      @Param("opType") String opType,
                      @Param("beginTime") OffsetDateTime beginTime,
                      @Param("endTime") OffsetDateTime endTime);

    /**
     * 按主键查询留痕详情（E803）。
     *
     * @param roomId 房间 ID
     * @param logId  留痕主键
     * @return 留痕；不存在或不属于该房间返回 null
     */
    EmgPlotLog selectByLogId(@Param("roomId") Long roomId, @Param("logId") Long logId);

    /**
     * 查询序号区间内的事件（E804 回放）。
     *
     * <p>与补拉的区别是带上界 maxSeq：回放要「重放到指定序号为止」，
     * 若只给 afterSeq，客户端拖动进度条时会把之后发生的操作也播出来。</p>
     *
     * @param roomId   房间 ID
     * @param afterSeq 起始序号（不含）
     * @param maxSeq   上界序号（含）
     * @param limit    最多返回条数
     * @return 事件列表，按 seq_no 升序
     */
    List<EmgPlotLog> selectSeqRange(@Param("roomId") Long roomId, @Param("afterSeq") long afterSeq,
                                    @Param("maxSeq") long maxSeq, @Param("limit") int limit);

    /**
     * 留痕总体统计（E806）：总条数、最小与最大序号。
     *
     * <p>返回 Map 而不是新建 DTO：只有三个标量字段，为避免一个仅在此处使用的 VO
     * 而引入第三层映射不值得；键名用双引号别名固定成驼峰，避免 PostgreSQL 把别名转小写。</p>
     *
     * @param roomId    房间 ID
     * @param beginTime 起始时间，可空
     * @param endTime   结束时间，可空
     * @return 含 total/minSeq/maxSeq 三个键的 Map
     */
    Map<String, Object> selectLogStat(@Param("roomId") Long roomId,
                                      @Param("beginTime") OffsetDateTime beginTime,
                                      @Param("endTime") OffsetDateTime endTime);

    /**
     * 按操作类型分组统计（E806）。
     *
     * @param roomId    房间 ID
     * @param beginTime 起始时间，可空
     * @param endTime   结束时间，可空
     * @return 每个元素含 opType 与 cnt 两个键
     */
    List<Map<String, Object>> selectStatByOpType(@Param("roomId") Long roomId,
                                                 @Param("beginTime") OffsetDateTime beginTime,
                                                 @Param("endTime") OffsetDateTime endTime);

    /**
     * 按操作人分组统计（E806）。
     *
     * @param roomId    房间 ID
     * @param beginTime 起始时间，可空
     * @param endTime   结束时间，可空
     * @return 每个元素含 operatorId、operatorName 与 cnt 三个键
     */
    List<Map<String, Object>> selectStatByOperator(@Param("roomId") Long roomId,
                                                   @Param("beginTime") OffsetDateTime beginTime,
                                                   @Param("endTime") OffsetDateTime endTime);
}
