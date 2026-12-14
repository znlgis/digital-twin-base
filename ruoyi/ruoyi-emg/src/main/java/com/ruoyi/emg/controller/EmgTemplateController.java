package com.ruoyi.emg.controller;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.emg.domain.dto.EmgCardTemplateUpsertDto;
import com.ruoyi.emg.domain.dto.EmgRoomTemplateUpsertDto;
import com.ruoyi.emg.domain.dto.EmgTemplateApplyDto;
import com.ruoyi.emg.domain.dto.EmgTextTemplateUpsertDto;
import com.ruoyi.emg.library.EmgTemplateService;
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

/**
 * 模板接口控制器（API-E601—E610）。
 *
 * <p>依据：详设 V1.0 §6.7 表 6-13。三套模板共用 /api/emg/template 前缀：</p>
 * <ul>
 *   <li>{@code /room/**} 事件模板；</li>
 *   <li>{@code /text/**} 文本模板；</li>
 *   <li>{@code /card/**} 卡片模板；</li>
 *   <li>{@code /apply} 应用与预览。</li>
 * </ul>
 *
 * @author 项目实施组
 */
@RestController
@DataSource(DataSourceType.SLAVE)
@RequestMapping("/api/emg/template")
public class EmgTemplateController extends BaseController {

    private final EmgTemplateService templateService;

    /**
     * 构造控制器。
     *
     * @param templateService 模板服务
     */
    public EmgTemplateController(EmgTemplateService templateService) {
        this.templateService = templateService;
    }

    /**
     * 事件模板分页（E601）。
     *
     * @param eventType 事件类型
     * @param keyword   关键字
     * @param pageNum   页码
     * @param pageSize  每页条数
     * @return 分页结果
     */
    @PreAuthorize("@ss.hasPermi('emg:template:list')")
    @GetMapping("/room/page")
    public AjaxResult pageRoom(@RequestParam(required = false) String eventType,
                               @RequestParam(required = false) String keyword,
                               @RequestParam(required = false) Integer pageNum,
                               @RequestParam(required = false) Integer pageSize) {
        return success(templateService.pageRoomTemplate(eventType, keyword, pageNum, pageSize,
                SecurityUtils.getUserId()));
    }

    /**
     * 新建事件模板（E602）。
     *
     * @param dto 入参
     * @return 模板视图
     */
    @PreAuthorize("@ss.hasPermi('emg:template:add')")
    @Log(title = "事件模板", businessType = BusinessType.INSERT)
    @PostMapping("/room")
    public AjaxResult createRoom(@RequestBody EmgRoomTemplateUpsertDto dto) {
        return success(templateService.createRoomTemplate(dto, SecurityUtils.getUserId()));
    }

    /**
     * 更新事件模板（E603）。
     *
     * @param id  模板 ID
     * @param dto 入参
     * @return 模板视图
     */
    @PreAuthorize("@ss.hasPermi('emg:template:edit')")
    @Log(title = "事件模板", businessType = BusinessType.UPDATE)
    @PutMapping("/room/{id}")
    public AjaxResult updateRoom(@PathVariable Long id, @RequestBody EmgRoomTemplateUpsertDto dto) {
        return success(templateService.updateRoomTemplate(id, dto, SecurityUtils.getUserId()));
    }

    /**
     * 删除事件模板（E604）。
     *
     * @param id 模板 ID
     * @return 删除结果
     */
    @PreAuthorize("@ss.hasPermi('emg:template:remove')")
    @Log(title = "事件模板", businessType = BusinessType.DELETE)
    @DeleteMapping("/room/{id}")
    public AjaxResult deleteRoom(@PathVariable Long id) {
        return success(templateService.deleteRoomTemplate(id, SecurityUtils.getUserId()));
    }

    /**
     * 文本模板分页（E605）。
     *
     * @param textType 类型
     * @param keyword  关键字
     * @param pageNum  页码
     * @param pageSize 每页条数
     * @return 分页结果
     */
    @PreAuthorize("@ss.hasPermi('emg:template:list')")
    @GetMapping("/text/page")
    public AjaxResult pageText(@RequestParam(required = false) String textType,
                               @RequestParam(required = false) String keyword,
                               @RequestParam(required = false) Integer pageNum,
                               @RequestParam(required = false) Integer pageSize) {
        return success(templateService.pageTextTemplate(textType, keyword, pageNum, pageSize,
                SecurityUtils.getUserId()));
    }

    /**
     * 新增或更新文本模板（E606）。
     *
     * @param dto 入参
     * @return 模板视图
     */
    @PreAuthorize("@ss.hasPermi('emg:template:add')")
    @Log(title = "文本模板", businessType = BusinessType.UPDATE)
    @PostMapping("/text")
    public AjaxResult saveText(@RequestBody EmgTextTemplateUpsertDto dto) {
        return success(templateService.saveTextTemplate(dto, SecurityUtils.getUserId()));
    }

    /**
     * 卡片模板分页（E607）。
     *
     * @param eventType 事件类型
     * @param keyword   关键字
     * @param pageNum   页码
     * @param pageSize  每页条数
     * @return 分页结果
     */
    @PreAuthorize("@ss.hasPermi('emg:template:list')")
    @GetMapping("/card/page")
    public AjaxResult pageCard(@RequestParam(required = false) String eventType,
                               @RequestParam(required = false) String keyword,
                               @RequestParam(required = false) Integer pageNum,
                               @RequestParam(required = false) Integer pageSize) {
        return success(templateService.pageCardTemplate(eventType, keyword, pageNum, pageSize,
                SecurityUtils.getUserId()));
    }

    /**
     * 新增或更新卡片模板（E608）。
     *
     * @param dto 入参
     * @return 模板视图
     */
    @PreAuthorize("@ss.hasPermi('emg:template:add')")
    @Log(title = "卡片模板", businessType = BusinessType.UPDATE)
    @PostMapping("/card")
    public AjaxResult saveCard(@RequestBody EmgCardTemplateUpsertDto dto) {
        return success(templateService.saveCardTemplate(dto, SecurityUtils.getUserId()));
    }

    /**
     * 模板应用到房间（E609）。
     *
     * @param dto 入参
     * @return 应用结果
     */
    @PreAuthorize("@ss.hasPermi('emg:template:edit')")
    @Log(title = "事件模板", businessType = BusinessType.UPDATE)
    @PostMapping("/apply")
    public AjaxResult apply(@RequestBody EmgTemplateApplyDto dto) {
        return success(templateService.apply(dto, SecurityUtils.getUserId(), resolveOperatorName()));
    }

    /**
     * 应用预览（E610）。
     *
     * @param roomNo     房间号
     * @param templateId 模板 ID
     * @return 预览结构
     */
    @PreAuthorize("@ss.hasPermi('emg:template:query')")
    @GetMapping("/apply/preview")
    public AjaxResult preview(@RequestParam String roomNo, @RequestParam Long templateId) {
        return success(templateService.preview(roomNo, templateId, SecurityUtils.getUserId()));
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
