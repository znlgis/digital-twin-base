package com.ruoyi.gis.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.gis.domain.GisTask;
import com.ruoyi.gis.service.GisTaskLogService;
import com.ruoyi.gis.service.GisTaskService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * 任务管理接口（API-401 起）。
 *
 * <p>依据：详细设计 §6.8 任务接口。本类只做参数接收与结果包装，
 * 数据源切换与事务在 Service 层完成。</p>
 *
 * @author 项目实施组
 */
@RestController
@RequestMapping("/gis/task")
public class GisTaskController extends BaseController {

    private final GisTaskService taskService;
    private final GisTaskLogService taskLogService;

    public GisTaskController(GisTaskService taskService, GisTaskLogService taskLogService) {
        this.taskService = taskService;
        this.taskLogService = taskLogService;
    }

    /**
     * 任务日志尾部（API-403）。
     *
     * <p>按 taskId 返回最后 N 行（时间正序）。前端任务中心「日志」抽屉按此渲染；
     * 失败排查时先看这个，再去容器 stdout 找全量。</p>
     *
     * @param taskId 任务 ID
     * @param limit  尾部行数，缺省 200，上限 2000
     * @return 日志行
     */
    @PreAuthorize("@ss.hasPermi('gis:task:query')")
    @GetMapping("/{taskId}/log")
    public AjaxResult log(@PathVariable Long taskId,
                          @RequestParam(required = false) Integer limit) {
        return success(taskLogService.tail(taskId, limit));
    }

    /**
     * 查询任务详情（API-401）。
     *
     * @param taskId 任务 ID
     * @return 任务
     */
    @PreAuthorize("@ss.hasPermi('gis:task:query')")
    @GetMapping("/{taskId}")
    public AjaxResult getInfo(@PathVariable Long taskId) {
        return success(taskService.getById(taskId));
    }

    /**
     * 分页查询任务（API-402）。
     *
     * @param taskType 类型过滤
     * @param status   状态过滤
     * @param pageNum  页码
     * @param pageSize 每页条数
     * @return 分页结果
     */
    @PreAuthorize("@ss.hasPermi('gis:task:list')")
    @GetMapping("/page")
    public AjaxResult page(@RequestParam(required = false) String taskType,
                           @RequestParam(required = false) String status,
                           @RequestParam(defaultValue = "1") int pageNum,
                           @RequestParam(defaultValue = "20") int pageSize) {
        return success(taskService.selectTaskPage(taskType, status, pageNum, pageSize));
    }

    /**
     * 创建任务（内部调用，供导入接口复用）。
     *
     * @param task 任务
     * @return 任务 ID
     */
    @PreAuthorize("@ss.hasPermi('gis:task:add')")
    @Log(title = "GIS任务", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult add(@RequestBody GisTask task) {
        return success(taskService.create(task));
    }

    /**
     * 取消任务（API-404）。
     *
     * @param taskId 任务 ID
     * @return 结果
     */
    @PreAuthorize("@ss.hasPermi('gis:task:cancel')")
    @Log(title = "GIS任务", businessType = BusinessType.UPDATE)
    @PostMapping("/{taskId}/cancel")
    public AjaxResult cancel(@PathVariable Long taskId) {
        return toAjax(taskService.cancel(taskId) ? 1 : 0);
    }

    /**
     * 重试任务（API-405）。
     *
     * @param taskId 任务 ID
     * @return 结果
     */
    @PreAuthorize("@ss.hasPermi('gis:task:retry')")
    @Log(title = "GIS任务", businessType = BusinessType.UPDATE)
    @PostMapping("/{taskId}/retry")
    public AjaxResult retry(@PathVariable Long taskId) {
        return toAjax(taskService.retry(taskId) ? 1 : 0);
    }
}