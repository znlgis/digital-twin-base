package com.ruoyi.emg.controller;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.emg.domain.dto.EmgActionBindDto;
import com.ruoyi.emg.domain.dto.EmgActionUpsertDto;
import com.ruoyi.emg.library.EmgActionService;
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

import java.util.UUID;

/**
 * 动作接口控制器（API-E401—E406）。
 *
 * <p>依据：详设 V1.0 §6.6 表 6-11。控制器只做三件事：取登录人、绑定路径参数、
 * 声明权限串；事务与判权在 {@link EmgActionService} 实现里。</p>
 *
 * <p><b>为什么 E405/E406 也挂在本控制器下</b>：它们的路径在 /api/emg/plot 下（图形维度），
 * 但语义属于「动作绑定」，与动作库同属一个服务。若拆到 EmgPlotController，
 * 标绘控制器就要依赖动作服务，形成「标绘 → 库」的反向依赖。</p>
 *
 * @author 项目实施组
 */
@RestController
@DataSource(DataSourceType.SLAVE)
@RequestMapping("/api/emg")
public class EmgActionController extends BaseController {

    private final EmgActionService actionService;

    /**
     * 构造控制器。
     *
     * @param actionService 动作服务
     */
    public EmgActionController(EmgActionService actionService) {
        this.actionService = actionService;
    }

    /**
     * 动作库分页（E401）。
     *
     * @param actionType 类型筛选
     * @param keyword    关键字
     * @param status     状态
     * @param pageNum    页码
     * @param pageSize   每页条数
     * @return 分页结果
     */
    @PreAuthorize("@ss.hasPermi('emg:action:list')")
    @GetMapping("/action/page")
    public AjaxResult page(@RequestParam(required = false) String actionType,
                           @RequestParam(required = false) String keyword,
                           @RequestParam(required = false) String status,
                           @RequestParam(required = false) Integer pageNum,
                           @RequestParam(required = false) Integer pageSize) {
        return success(actionService.page(actionType, keyword, status, pageNum, pageSize));
    }

    /**
     * 新增动作（E402）。
     *
     * @param dto 入参
     * @return 动作视图
     */
    @PreAuthorize("@ss.hasPermi('emg:action:add')")
    @Log(title = "动作库", businessType = BusinessType.INSERT)
    @PostMapping("/action")
    public AjaxResult create(@RequestBody EmgActionUpsertDto dto) {
        return success(actionService.create(dto, SecurityUtils.getUserId()));
    }

    /**
     * 修改动作（E403）。
     *
     * @param id  动作 ID
     * @param dto 入参
     * @return 动作视图
     */
    @PreAuthorize("@ss.hasPermi('emg:action:edit')")
    @Log(title = "动作库", businessType = BusinessType.UPDATE)
    @PutMapping("/action/{id}")
    public AjaxResult update(@PathVariable Long id, @RequestBody EmgActionUpsertDto dto) {
        return success(actionService.update(id, dto, SecurityUtils.getUserId()));
    }

    /**
     * 删除动作（E404）。
     *
     * @param id 动作 ID
     * @return 删除结果
     */
    @PreAuthorize("@ss.hasPermi('emg:action:remove')")
    @Log(title = "动作库", businessType = BusinessType.DELETE)
    @DeleteMapping("/action/{id}")
    public AjaxResult remove(@PathVariable Long id) {
        return success(actionService.remove(id, SecurityUtils.getUserId()));
    }

    /**
     * 绑定动作到图形（E405）。
     *
     * @param roomNo 房间号
     * @param plotId 图形 UUID
     * @param dto    入参
     * @return 绑定结果（含 bindId 与广播序号）
     */
    @PreAuthorize("@ss.hasPermi('emg:action:add')")
    @Log(title = "动作绑定", businessType = BusinessType.INSERT)
    @PostMapping("/plot/{roomNo}/{plotId}/action")
    public AjaxResult bind(@PathVariable String roomNo, @PathVariable UUID plotId,
                           @RequestBody EmgActionBindDto dto) {
        return success(actionService.bind(roomNo, plotId, dto, SecurityUtils.getUserId(),
                resolveOperatorName()));
    }

    /**
     * 解绑动作（E406）。
     *
     * @param roomNo 房间号
     * @param plotId 图形 UUID
     * @param bindId 绑定 ID
     * @return 解绑结果
     */
    @PreAuthorize("@ss.hasPermi('emg:action:remove')")
    @Log(title = "动作绑定", businessType = BusinessType.DELETE)
    @DeleteMapping("/plot/{roomNo}/{plotId}/action")
    public AjaxResult unbind(@PathVariable String roomNo, @PathVariable UUID plotId,
                             @RequestParam Long bindId) {
        return success(actionService.unbind(roomNo, plotId, bindId, SecurityUtils.getUserId(),
                resolveOperatorName()));
    }

    /**
     * 取操作人展示名（留痕快照用）。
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
            // 非 Web 线程取不到登录态，退回用户名
        }
        return SecurityUtils.getUsername();
    }
}
