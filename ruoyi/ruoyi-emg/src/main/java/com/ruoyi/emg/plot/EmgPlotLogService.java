package com.ruoyi.emg.plot;

import com.ruoyi.emg.domain.vo.EmgPlotExportVo;
import com.ruoyi.emg.domain.vo.EmgPlotLogDetailVo;
import com.ruoyi.emg.domain.vo.EmgPlotLogPageVo;
import com.ruoyi.emg.domain.vo.EmgPlotLogStatVo;
import com.ruoyi.emg.domain.vo.EmgPlotReplayVo;
import com.ruoyi.emg.domain.vo.EmgRoomEventPageVo;

import java.time.OffsetDateTime;

/**
 * 留痕与回放服务（API-E801—E806，详设 V1.0 §6.9 表 6-17 与 §8.5 表 8-6）。
 *
 * <h3>接口编号与委派规格的对应关系</h3>
 * 委派规格 §3 用 E802/E803/E804 指代「留痕分页 / 按序取快照 / 导出回放」三类能力，
 * 而权威文档 §6.9 表 6-17 定义了 E801—E806 六个接口。本实现按权威文档落地六个接口，
 * 委派规格的三类能力分别落在：留痕分页 = E801、按 seq 取快照 = E804、导出 = E805。
 * 这样既不丢能力，也不会因为自创编号让接口清单与文档对不上（文档与实现的接口清单是验收项）。</p>
 *
 * <h3>读取口径</h3>
 * <ul>
 *   <li>回放数据源是同一张 emg_plot_log：与实时流共用 seq，回放顺序天然等于现场顺序；</li>
 *   <li>单页上限 500（表 4-7「回放分页每页 500 条」），1 万条留痕 20 页拉完；</li>
 *   <li>留痕只增不改不删，因此分页允许 offset，不担心幻读导致的重复行。</li>
 * </ul>
 *
 * @author 项目实施组
 */
public interface EmgPlotLogService {

    /**
     * 留痕分页（E801，按人/类型/时间筛选）。
     *
     * @param roomNo     房间号
     * @param operatorId 操作人筛选，可空
     * @param opType     操作类型筛选（11 类之一），可空
     * @param beginTime  起始时间（含），可空
     * @param endTime    结束时间（含），可空
     * @param pageNum    页码，从 1 开始
     * @param pageSize   每页条数 1—200
     * @param userId     查看者用户 ID
     * @return 分页结果，最新在前
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 分页/时间范围/操作类型非法抛 6103/6109；
     *         房间不存在抛 6111；非成员抛 6007
     */
    EmgPlotLogPageVo page(String roomNo, Long operatorId, String opType, OffsetDateTime beginTime,
                          OffsetDateTime endTime, int pageNum, int pageSize, Long userId);

    /**
     * 时间轴（E802）：按序号键集分页，与实时流同信封。
     *
     * <p>直接复用补拉实现：时间轴与补拉在协议上是同一件事，只是入口权限串不同；
     * 另写一份会让两处信封结构随时间漂移。</p>
     *
     * @param roomNo   房间号
     * @param afterSeq 起始序号（不含），缺省 0
     * @param pageSize 单页条数 1—1000
     * @param userId   查看者用户 ID
     * @return 事件页
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 房间不存在抛 6111；非成员抛 6007
     */
    EmgRoomEventPageVo timeline(String roomNo, Long afterSeq, Integer pageSize, Long userId);

    /**
     * 单条留痕详情（E803）。
     *
     * @param roomNo 房间号
     * @param logId  留痕主键
     * @param userId 查看者用户 ID
     * @return 详情（含前后快照）
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 记录不存在抛 6114；非成员抛 6007
     */
    EmgPlotLogDetailVo detail(String roomNo, Long logId, Long userId);

    /**
     * 回放到指定序号（E804）。
     *
     * @param roomNo   房间号
     * @param afterSeq 起始序号（不含），可空按 0
     * @param maxSeq   上界序号（含），可空按房间当前最大序号
     * @param pageSize 单页条数 1—500，可空默认 500
     * @param userId   查看者用户 ID
     * @return 事件页与首帧底图
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 序号越界抛 6030；非成员抛 6007；房间不存在抛 6111
     */
    EmgPlotReplayVo replay(String roomNo, Long afterSeq, Long maxSeq, Integer pageSize, Long userId);

    /**
     * 导出留痕（E805，经 SPI-09 异步任务）。
     *
     * @param roomNo    房间号
     * @param operatorId 操作人筛选，可空
     * @param opType    操作类型筛选，可空
     * @param beginTime 起始时间，可空
     * @param endTime   结束时间，可空
     * @param userId    操作人用户 ID
     * @return 平台任务号
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 平台不可用抛 6032
     */
    EmgPlotExportVo export(String roomNo, Long operatorId, String opType, OffsetDateTime beginTime,
                           OffsetDateTime endTime, Long userId);

    /**
     * 留痕统计（E806）。
     *
     * @param roomNo    房间号
     * @param beginTime 起始时间，可空
     * @param endTime   结束时间，可空
     * @param userId    查看者用户 ID
     * @return 总条数、序号区间与分组统计
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 时间范围非法抛 6109；非成员抛 6007
     */
    EmgPlotLogStatVo stat(String roomNo, OffsetDateTime beginTime, OffsetDateTime endTime, Long userId);
}
