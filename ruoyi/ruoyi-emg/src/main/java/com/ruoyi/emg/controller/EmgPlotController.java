package com.ruoyi.emg.controller;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.emg.domain.dto.EmgPlotBatchPermDto;
import com.ruoyi.emg.domain.dto.EmgPlotCreateDto;
import com.ruoyi.emg.domain.dto.EmgPlotLockDto;
import com.ruoyi.emg.domain.dto.EmgPlotPermDto;
import com.ruoyi.emg.domain.dto.EmgPlotUpdateDto;
import com.ruoyi.emg.domain.dto.EmgPlotVisibleDto;
import com.ruoyi.emg.domain.dto.EmgPlotZindexDto;
import com.ruoyi.emg.plot.EmgPlotService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

/**
 * 标绘接口控制器（API-E301—E312）。
 *
 * <p>依据：详设 V1.0 §6.5 表 6-8/6-9/6-10。本类只做四件事：取当前登录人、绑定路径与
 * 请求参数、权限串声明、把结果包进 RuoYi 统一响应；所有业务判断与事务边界在
 * {@link EmgPlotService} 实现里。</p>
 *
 * <h3>为什么写接口都带 @Log</h3>
 * 平台的 {@code @Log} 走操作日志切面，与管理端其它模块一致；它是平台审计，
 * 与业务留痕（emg_plot_log）是两回事：前者记录「哪个账号调了哪个接口」，
 * 后者记录「谁在房间事件流里改了哪张图」。两者都需要，不能互相替代。</p>
 *
 * <h3>为什么 operatorName 在控制器取</h3>
 * 留痕里要存操作人姓名快照（避免回放时回查平台用户表）。姓名来自登录态，
 * 只有入口层拿得到；服务层不依赖 SecurityContext，单测才能直接构造调用。</p>
 *
 * @author 项目实施组
 */
@RestController
@DataSource(DataSourceType.SLAVE)
@RequestMapping("/api/emg/plot")
public class EmgPlotController extends BaseController {

    private final EmgPlotService plotService;

    /**
     * 构造控制器。
     *
     * @param plotService 标绘服务
     */
    public EmgPlotController(EmgPlotService plotService) {
        this.plotService = plotService;
    }

    /**
     * 图形键集分页（E301）。
     *
     * @param roomNo     房间号
     * @param lastZindex 游标层级
     * @param lastPlotId 游标主键
     * @param bbox       四至 [minX,minY,maxX,maxY]（4490）
     * @param pageSize   每页条数
     * @return 图形页
     */
    @PreAuthorize("@ss.hasPermi('emg:plot:list')")
    @GetMapping("/{roomNo}/page")
    public AjaxResult page(@PathVariable String roomNo,
                           @RequestParam(required = false) Integer lastZindex,
                           @RequestParam(required = false) UUID lastPlotId,
                           @RequestParam(required = false) List<Double> bbox,
                           @RequestParam(required = false) Integer pageSize) {
        return success(plotService.page(roomNo, lastZindex, lastPlotId, bbox, pageSize,
                SecurityUtils.getUserId()));
    }

    /**
     * 新增图形（E302）。
     *
     * @param roomNo 房间号
     * @param dto    入参
     * @return 图形 UUID、版本号与序号
     */
    @PreAuthorize("@ss.hasPermi('emg:plot:add')")
    @Log(title = "应急标绘", businessType = BusinessType.INSERT)
    @PostMapping("/{roomNo}")
    public AjaxResult create(@PathVariable String roomNo, @Valid @RequestBody EmgPlotCreateDto dto) {
        return success(plotService.create(roomNo, dto, SecurityUtils.getUserId(), resolveOperatorName()));
    }

    /**
     * 修改图形（E303）。
     *
     * @param roomNo 房间号
     * @param plotId 图形 UUID
     * @param dto    入参
     * @return 更新后的版本号与序号
     */
    @PreAuthorize("@ss.hasPermi('emg:plot:edit')")
    @Log(title = "应急标绘", businessType = BusinessType.UPDATE)
    @PutMapping("/{roomNo}/{plotId}")
    public AjaxResult update(@PathVariable String roomNo, @PathVariable UUID plotId,
                             @Valid @RequestBody EmgPlotUpdateDto dto) {
        return success(plotService.update(roomNo, plotId, dto, SecurityUtils.getUserId(),
                resolveOperatorName()));
    }

    /**
     * 删除图形（E304）。
     *
     * @param roomNo 房间号
     * @param plotId 图形 UUID
     * @return 删除事件序号
     */
    @PreAuthorize("@ss.hasPermi('emg:plot:remove')")
    @Log(title = "应急标绘", businessType = BusinessType.DELETE)
    @DeleteMapping("/{roomNo}/{plotId}")
    public AjaxResult delete(@PathVariable String roomNo, @PathVariable UUID plotId) {
        return success(plotService.delete(roomNo, plotId, SecurityUtils.getUserId(), resolveOperatorName()));
    }

    /**
     * 视图级显隐（E305）。
     *
     * @param roomNo 房间号
     * @param plotId 图形 UUID
     * @param dto    入参
     * @return 目标状态与序号
     */
    @PreAuthorize("@ss.hasPermi('emg:plot:edit')")
    @Log(title = "应急标绘", businessType = BusinessType.UPDATE)
    @PutMapping("/{roomNo}/{plotId}/visible")
    public AjaxResult visible(@PathVariable String roomNo, @PathVariable UUID plotId,
                              @Valid @RequestBody EmgPlotVisibleDto dto) {
        return success(plotService.setVisible(roomNo, plotId, dto, SecurityUtils.getUserId(),
                resolveOperatorName()));
    }

    /**
     * 锁定或解锁（E306）。
     *
     * @param roomNo 房间号
     * @param plotId 图形 UUID
     * @param dto    入参
     * @return 目标状态与序号
     */
    @PreAuthorize("@ss.hasPermi('emg:plot:edit')")
    @Log(title = "应急标绘", businessType = BusinessType.UPDATE)
    @PutMapping("/{roomNo}/{plotId}/lock")
    public AjaxResult lock(@PathVariable String roomNo, @PathVariable UUID plotId,
                           @Valid @RequestBody EmgPlotLockDto dto) {
        return success(plotService.setLocked(roomNo, plotId, dto, SecurityUtils.getUserId(),
                resolveOperatorName()));
    }

    /**
     * 批量层级调整（E307）。
     *
     * @param roomNo 房间号
     * @param dto    入参
     * @return 应用后的层级与序号
     */
    @PreAuthorize("@ss.hasPermi('emg:plot:edit')")
    @Log(title = "应急标绘", businessType = BusinessType.UPDATE)
    @PutMapping("/{roomNo}/zindex")
    public AjaxResult zindex(@PathVariable String roomNo, @Valid @RequestBody EmgPlotZindexDto dto) {
        return success(plotService.reorder(roomNo, dto, SecurityUtils.getUserId(), resolveOperatorName()));
    }

    /**
     * 单图形权限（E308）。
     *
     * @param roomNo 房间号
     * @param plotId 图形 UUID
     * @param dto    入参
     * @return 变更后的授权列表与序号
     */
    @PreAuthorize("@ss.hasPermi('emg:plot:edit')")
    @Log(title = "应急标绘", businessType = BusinessType.UPDATE)
    @PutMapping("/{roomNo}/{plotId}/perm")
    public AjaxResult perm(@PathVariable String roomNo, @PathVariable UUID plotId,
                           @Valid @RequestBody EmgPlotPermDto dto) {
        return success(plotService.setPerm(roomNo, plotId, dto, SecurityUtils.getUserId(),
                resolveOperatorName()));
    }

    /**
     * 批量图形权限（E309）。
     *
     * @param roomNo 房间号
     * @param dto    入参
     * @return 批量结果与序号
     */
    @PreAuthorize("@ss.hasPermi('emg:plot:edit')")
    @Log(title = "应急标绘", businessType = BusinessType.UPDATE)
    @PostMapping("/{roomNo}/batch/perm")
    public AjaxResult batchPerm(@PathVariable String roomNo, @Valid @RequestBody EmgPlotBatchPermDto dto) {
        return success(plotService.batchPerm(roomNo, dto, SecurityUtils.getUserId(), resolveOperatorName()));
    }

    /**
     * 卡片渲染数据（E310）。
     *
     * @param roomNo 房间号
     * @param plotId 图形 UUID
     * @return 卡片数据
     */
    @PreAuthorize("@ss.hasPermi('emg:plot:query')")
    @GetMapping("/{roomNo}/{plotId}/card")
    public AjaxResult card(@PathVariable String roomNo, @PathVariable UUID plotId) {
        return success(plotService.card(roomNo, plotId, SecurityUtils.getUserId()));
    }

    /**
     * 导入图形（E311）。
     *
     * @param roomNo 房间号
     * @param file   上传文件（JSON/GeoJSON，≤5MB）
     * @return 成功数、失败明细与序号
     */
    @PreAuthorize("@ss.hasPermi('emg:plot:add')")
    @Log(title = "应急标绘", businessType = BusinessType.IMPORT)
    @PostMapping("/{roomNo}/import")
    public AjaxResult importPlots(@PathVariable String roomNo, @RequestParam("file") MultipartFile file) {
        return success(plotService.importPlots(roomNo, file, SecurityUtils.getUserId(), resolveOperatorName()));
    }

    /**
     * 异步导出图形（E312）。
     *
     * @param roomNo 房间号
     * @return 任务号
     */
    @PreAuthorize("@ss.hasPermi('emg:plot:export')")
    @GetMapping("/{roomNo}/export")
    public AjaxResult export(@PathVariable String roomNo) {
        return success(plotService.export(roomNo, SecurityUtils.getUserId()));
    }

    /**
     * 取操作人展示名（留痕快照用）。
     *
     * <p>优先昵称、退回登录名：成员面板与时间轴展示的都是「人看得懂的名字」，
     * 登录名在部分单位是工号，直接展示会让复盘记录难以阅读。</p>
     *
     * @return 非空姓名
     */
    private String resolveOperatorName() {
        try {
            var loginUser = SecurityUtils.getLoginUser();
            if (loginUser != null && loginUser.getUser() != null
                    && loginUser.getUser().getNickName() != null
                    && !loginUser.getUser().getNickName().isBlank()) {
                return loginUser.getUser().getNickName();
            }
        } catch (RuntimeException e) {
            // 异步或非 Web 线程下取不到登录态，退回用户名
        }
        return SecurityUtils.getUsername();
    }
}
