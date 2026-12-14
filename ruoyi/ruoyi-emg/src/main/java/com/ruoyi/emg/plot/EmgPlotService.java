package com.ruoyi.emg.plot;

import com.ruoyi.emg.domain.dto.EmgPlotBatchPermDto;
import com.ruoyi.emg.domain.dto.EmgPlotCreateDto;
import com.ruoyi.emg.domain.dto.EmgPlotLockDto;
import com.ruoyi.emg.domain.dto.EmgPlotPermDto;
import com.ruoyi.emg.domain.dto.EmgPlotUpdateDto;
import com.ruoyi.emg.domain.dto.EmgPlotVisibleDto;
import com.ruoyi.emg.domain.dto.EmgPlotZindexDto;
import com.ruoyi.emg.domain.vo.EmgPlotBatchPermVo;
import com.ruoyi.emg.domain.vo.EmgPlotCardVo;
import com.ruoyi.emg.domain.vo.EmgPlotExportVo;
import com.ruoyi.emg.domain.vo.EmgPlotImportVo;
import com.ruoyi.emg.domain.vo.EmgPlotLockVo;
import com.ruoyi.emg.domain.vo.EmgPlotPageVo;
import com.ruoyi.emg.domain.vo.EmgPlotPermVo;
import com.ruoyi.emg.domain.vo.EmgPlotVisibleVo;
import com.ruoyi.emg.domain.vo.EmgPlotWriteVo;
import com.ruoyi.emg.domain.vo.EmgPlotZindexVo;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

/**
 * 标绘域服务（API-E301—E312，详设 V1.0 §6.5 表 6-8/6-9/6-10）。
 *
 * <h3>统一约束（实现时必须守住）</h3>
 * <ul>
 *   <li><b>写操作与留痕同事务</b>：每个写方法标 {@code @Transactional(rollbackFor = Exception.class)}，
 *       事务内先改 emg_plot（或 emg_plot_perm），再经
 *       {@link com.ruoyi.emg.log.EmgRoomEventService#append} 取号并写 emg_plot_log；
 *       任何一步失败整体回滚，保证「有操作必有痕、有痕必有操作」（§5.5）。</li>
 *   <li><b>序号唯一来源</b>：禁止在本包内自增计数器或另建事件表；实时广播与留痕共用
 *       append 分配的 seq（§3.3）。</li>
 *   <li><b>判权顺序</b>：房间成员权限（VIEW/PLOT/EDIT）→ 图形级可见/可编辑 → 图形锁。
 *       写标绘要求 ≥PLOT，删除与权限变更要求 ≥EDIT（§6.5 正文）。</li>
 *   <li><b>显隐不落库</b>：E305 只写 HIDE/SHOW 留痕并广播 PLOT_VISIBLE，不改 emg_plot.visible
 *       （§3.5 取舍 + F7-04「刷新后恢复默认可见」）。</li>
 *   <li><b>版本号只跟踪内容</b>：类型、几何、样式、图标、文本、卡片模板参与乐观锁；
 *       显隐、锁定、层级、授权不递增版本号，避免非内容操作把正在编辑者的版本打失效。</li>
 * </ul>
 *
 * <p><b>数据源</b>：本接口的实现不标 {@code @DataSource}，由入口层（Controller、WebSocket 处理器）
 * 声明 slave，内部用 {@code EmgDataSourceContext} 可重入包裹；理由见
 * {@code EmgRoomServiceImpl} 的类注释。</p>
 *
 * @author 项目实施组
 */
public interface EmgPlotService {

    /**
     * 图形键集分页（E301）。
     *
     * @param roomNo      房间号
     * @param lastZindex  游标层级，首页为空
     * @param lastPlotId  游标主键，必须与 lastZindex 成对，首页为空
     * @param bbox        四至过滤 [minX,minY,maxX,maxY]（EPSG:4490），可空
     * @param pageSize    每页条数 1—200，可空默认 200
     * @param userId      查看者用户 ID
     * @return 图形页、下一页游标与 hasMore
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 游标不成对/bbox 非法/分页越界抛 6103；
     *         房间不存在抛 6111；非成员抛 6007；已被移除抛 6009
     */
    EmgPlotPageVo page(String roomNo, Integer lastZindex, UUID lastPlotId, List<Double> bbox,
                       Integer pageSize, Long userId);

    /**
     * 新增图形（E302）。
     *
     * @param roomNo       房间号
     * @param dto          入参
     * @param userId       操作人用户 ID
     * @param operatorName 操作人姓名快照
     * @return 图形 UUID、版本号与广播序号
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 参数非法抛 6101；房间已关闭/过期抛 6002/6003；
     *         权限不足抛 6008；重复提交抛 6104；数量超限抛 6014；类型不支持抛 6015；几何非法抛 6115
     */
    EmgPlotWriteVo create(String roomNo, EmgPlotCreateDto dto, Long userId, String operatorName);

    /**
     * 修改图形（E303）。
     *
     * @param roomNo       房间号
     * @param plotId       图形 UUID
     * @param dto          入参（versionNo 必填）
     * @param userId       操作人用户 ID
     * @param operatorName 操作人姓名快照
     * @return 更新后的版本号与序号
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 无编辑权限抛 6016；几何非法抛 6115；
     *         图形锁抛 6012；版本冲突抛 6013（异常 data 带最新图形）；图形不存在抛 6011
     */
    EmgPlotWriteVo update(String roomNo, UUID plotId, EmgPlotUpdateDto dto, Long userId, String operatorName);

    /**
     * 删除图形（E304，需 EDIT 权限）。
     *
     * @param roomNo       房间号
     * @param plotId       图形 UUID
     * @param userId       操作人用户 ID
     * @param operatorName 操作人姓名快照
     * @return 删除事件序号
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 权限不足抛 6008；图形锁抛 6012；图形不存在抛 6011
     */
    long delete(String roomNo, UUID plotId, Long userId, String operatorName);

    /**
     * 视图级显隐（E305）。
     *
     * @param roomNo       房间号
     * @param plotId       图形 UUID
     * @param dto          入参
     * @param userId       操作人用户 ID
     * @param operatorName 操作人姓名快照
     * @return 目标状态与序号
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 图形不存在抛 6011；权限不足抛 6008；
     *         无编辑权限抛 6016
     */
    EmgPlotVisibleVo setVisible(String roomNo, UUID plotId, EmgPlotVisibleDto dto, Long userId,
                                String operatorName);

    /**
     * 锁定或解锁（E306）。
     *
     * @param roomNo       房间号
     * @param plotId       图形 UUID
     * @param dto          入参
     * @param userId       操作人用户 ID
     * @param operatorName 操作人姓名快照
     * @return 目标状态与序号
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 无权限解锁/修改抛 6012；权限不足抛 6008
     */
    EmgPlotLockVo setLocked(String roomNo, UUID plotId, EmgPlotLockDto dto, Long userId, String operatorName);

    /**
     * 批量层级调整（E307，单次 ≤200）。
     *
     * @param roomNo       房间号
     * @param dto          入参
     * @param userId       操作人用户 ID
     * @param operatorName 操作人姓名快照
     * @return 应用后的层级与序号
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 批量超限抛 6018；图形不存在抛 6011；
     *         图形锁抛 6012；权限不足抛 6008
     */
    EmgPlotZindexVo reorder(String roomNo, EmgPlotZindexDto dto, Long userId, String operatorName);

    /**
     * 单图形权限（E308，需 EDIT 权限）。
     *
     * @param roomNo       房间号
     * @param plotId       图形 UUID
     * @param dto          入参
     * @param userId       操作人用户 ID
     * @param operatorName 操作人姓名快照
     * @return 变更后的完整授权列表与序号
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 权限不足抛 6008；撤销目标不存在抛 6116；
     *         授权值非法抛 6101
     */
    EmgPlotPermVo setPerm(String roomNo, UUID plotId, EmgPlotPermDto dto, Long userId, String operatorName);

    /**
     * 批量图形权限（E309，plotIds ≤500，需 EDIT 权限）。
     *
     * @param roomNo       房间号
     * @param dto          入参
     * @param userId       操作人用户 ID
     * @param operatorName 操作人姓名快照
     * @return 批量结果与合并广播序号
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 批量超限抛 6018；权限不足抛 6008；
     *         图形不存在抛 6011；撤销目标不存在抛 6116
     */
    EmgPlotBatchPermVo batchPerm(String roomNo, EmgPlotBatchPermDto dto, Long userId, String operatorName);

    /**
     * 卡片渲染数据（E310）。
     *
     * @param roomNo 房间号
     * @param plotId 图形 UUID
     * @param userId 查看者用户 ID
     * @return 卡片渲染数据
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 图形不存在抛 6111；
     *         图形不可见、未绑定模板或模板能力未装配抛 6114
     */
    EmgPlotCardVo card(String roomNo, UUID plotId, Long userId);

    /**
     * 导入图形（E311，JSON/GeoJSON ≤5MB，每 200 条一批）。
     *
     * @param roomNo       房间号
     * @param file         上传文件
     * @param userId       操作人用户 ID
     * @param operatorName 操作人姓名快照
     * @return 成功数、失败明细与汇总广播序号
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 文件为空/超限/格式非法抛 6106；
     *         权限不足抛 6008；数量超限抛 6014
     */
    EmgPlotImportVo importPlots(String roomNo, MultipartFile file, Long userId, String operatorName);

    /**
     * 异步导出图形（E312，经 SPI-09）。
     *
     * @param roomNo 房间号
     * @param userId 操作人用户 ID
     * @return 平台任务号
     * @throws com.ruoyi.emg.domain.exception.EmgBizException 房间不存在抛 6111；平台不可用抛 6032
     */
    EmgPlotExportVo export(String roomNo, Long userId);
}
