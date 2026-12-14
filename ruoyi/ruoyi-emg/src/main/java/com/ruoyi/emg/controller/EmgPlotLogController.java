package com.ruoyi.emg.controller;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.emg.plot.EmgPlotLogService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

/**
 * 留痕与回放接口控制器（API-E801—E806）。
 *
 * <p>依据：详设 V1.0 §6.9 表 6-17。时间参数统一用 ISO 8601（{@code 2026-01-01T00:00:00+08:00}）：
 * 详设 §4.6 规定接口出入参用 ISO 8601，实时消息才用毫秒时间戳；
 * 混用两种格式会让前端在筛选回放时区上出错。</p>
 *
 * <p><b>接口编号口径</b>：委派规格用 E802/E803/E804 指代三类能力，权威文档 §6.9 定义
 * E801—E806 六个接口。本控制器按权威文档实现，委派规格的能力分别落在 E801/E804/E805，
 * 详见 {@link EmgPlotLogService} 的类注释。</p>
 *
 * @author 项目实施组
 */
@RestController
@DataSource(DataSourceType.SLAVE)
@RequestMapping("/api/emg/log")
public class EmgPlotLogController extends BaseController {

    private final EmgPlotLogService logService;

    /**
     * 构造控制器。
     *
     * @param logService 留痕服务
     */
    public EmgPlotLogController(EmgPlotLogService logService) {
        this.logService = logService;
    }

    /**
     * 留痕分页（E801）。
     *
     * @param roomNo    房间号
     * @param operatorId 操作人筛选
     * @param opType    操作类型筛选
     * @param beginTime 起始时间（ISO 8601）
     * @param endTime   结束时间（ISO 8601）
     * @param pageNum   页码
     * @param pageSize  每页条数
     * @return 分页结果
     */
    @PreAuthorize("@ss.hasPermi('emg:log:list')")
    @GetMapping("/{roomNo}/page")
    public AjaxResult page(@PathVariable String roomNo,
                           @RequestParam(required = false) Long operatorId,
                           @RequestParam(required = false) String opType,
                           @RequestParam(required = false)
                           @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime beginTime,
                           @RequestParam(required = false)
                           @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime endTime,
                           @RequestParam(defaultValue = "1") int pageNum,
                           @RequestParam(defaultValue = "20") int pageSize) {
        return success(logService.page(roomNo, operatorId, opType, beginTime, endTime, pageNum, pageSize,
                SecurityUtils.getUserId()));
    }

    /**
     * 时间轴（E802）。
     *
     * @param roomNo   房间号
     * @param afterSeq 起始序号
     * @param pageSize 单页条数
     * @return 事件页
     */
    @PreAuthorize("@ss.hasPermi('emg:log:list')")
    @GetMapping("/{roomNo}/timeline")
    public AjaxResult timeline(@PathVariable String roomNo,
                               @RequestParam(defaultValue = "0") long afterSeq,
                               @RequestParam(required = false) Integer pageSize) {
        return success(logService.timeline(roomNo, afterSeq, pageSize, SecurityUtils.getUserId()));
    }

    /**
     * 单条留痕详情（E803）。
     *
     * @param roomNo 房间号
     * @param logId  留痕主键
     * @return 详情
     */
    @PreAuthorize("@ss.hasPermi('emg:log:query')")
    @GetMapping("/{roomNo}/{logId}")
    public AjaxResult detail(@PathVariable String roomNo, @PathVariable Long logId) {
        return success(logService.detail(roomNo, logId, SecurityUtils.getUserId()));
    }

    /**
     * 回放到指定序号（E804）。
     *
     * @param roomNo   房间号
     * @param afterSeq 起始序号
     * @param maxSeq   上界序号
     * @param pageSize 单页条数
     * @return 事件页与首帧底图
     */
    @PreAuthorize("@ss.hasPermi('emg:log:replay')")
    @GetMapping("/{roomNo}/replay")
    public AjaxResult replay(@PathVariable String roomNo,
                             @RequestParam(required = false) Long afterSeq,
                             @RequestParam(required = false) Long maxSeq,
                             @RequestParam(required = false) Integer pageSize) {
        return success(logService.replay(roomNo, afterSeq, maxSeq, pageSize, SecurityUtils.getUserId()));
    }

    /**
     * 导出留痕（E805）。
     *
     * @param roomNo    房间号
     * @param operatorId 操作人筛选
     * @param opType    操作类型筛选
     * @param beginTime 起始时间
     * @param endTime   结束时间
     * @return 任务号
     */
    @PreAuthorize("@ss.hasPermi('emg:log:export')")
    @GetMapping("/{roomNo}/export")
    public AjaxResult export(@PathVariable String roomNo,
                             @RequestParam(required = false) Long operatorId,
                             @RequestParam(required = false) String opType,
                             @RequestParam(required = false)
                             @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime beginTime,
                             @RequestParam(required = false)
                             @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime endTime) {
        return success(logService.export(roomNo, operatorId, opType, beginTime, endTime,
                SecurityUtils.getUserId()));
    }

    /**
     * 留痕统计（E806）。
     *
     * @param roomNo    房间号
     * @param beginTime 起始时间
     * @param endTime   结束时间
     * @return 统计结果
     */
    @PreAuthorize("@ss.hasPermi('emg:log:list')")
    @GetMapping("/{roomNo}/stat")
    public AjaxResult stat(@PathVariable String roomNo,
                           @RequestParam(required = false)
                           @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime beginTime,
                           @RequestParam(required = false)
                           @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime endTime) {
        return success(logService.stat(roomNo, beginTime, endTime, SecurityUtils.getUserId()));
    }
}
