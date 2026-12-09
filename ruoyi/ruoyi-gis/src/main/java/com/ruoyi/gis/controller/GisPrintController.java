package com.ruoyi.gis.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.gis.domain.GisExportRecord;
import com.ruoyi.gis.domain.GisPrintTemplate;
import com.ruoyi.gis.service.GisPrintService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 出图与导出归档接口（P311，§6.10）。
 *
 * @author 项目实施组
 */
@RestController
@RequestMapping("/gis/print")
public class GisPrintController extends BaseController {

    private final GisPrintService printService;

    public GisPrintController(GisPrintService printService) {
        this.printService = printService;
    }

    /**
     * 分页查询出图模板。
     *
     * @param pageNum  页码
     * @param pageSize 条数
     * @return 分页结果
     */
    @PreAuthorize("@ss.hasPermi('gis:print:list')")
    @GetMapping("/template/page")
    public AjaxResult templatePage(@RequestParam(defaultValue = "1") int pageNum,
                                   @RequestParam(defaultValue = "20") int pageSize) {
        return success(printService.pageTemplates(getUserId(), pageNum, pageSize));
    }

    /**
     * 新增出图模板。
     *
     * @param t 模板
     * @return 模板 ID
     */
    @PreAuthorize("@ss.hasPermi('gis:print:add')")
    @Log(title = "出图模板", businessType = BusinessType.INSERT)
    @PostMapping("/template")
    public AjaxResult addTemplate(@RequestBody GisPrintTemplate t) {
        return success(printService.insertTemplate(t, getUserId(), getUsername()));
    }

    /**
     * 修改出图模板。
     *
     * @param t 模板
     * @return 结果
     */
    @PreAuthorize("@ss.hasPermi('gis:print:edit')")
    @Log(title = "出图模板", businessType = BusinessType.UPDATE)
    @PutMapping("/template")
    public AjaxResult editTemplate(@RequestBody GisPrintTemplate t) {
        return toAjax(printService.updateTemplate(t, getUserId(), getUsername()));
    }

    /**
     * 删除出图模板。
     *
     * @param templateId 模板 ID
     * @return 结果
     */
    @PreAuthorize("@ss.hasPermi('gis:print:remove')")
    @Log(title = "出图模板", businessType = BusinessType.DELETE)
    @DeleteMapping("/template/{templateId}")
    public AjaxResult delTemplate(@PathVariable Long templateId) {
        return toAjax(printService.deleteTemplate(templateId, getUserId()));
    }

    /**
     * 归档前端已合成的出图文件（§6.10 第二步）。
     *
     * @param body 请求体（fileName / base64Data / paramsJson）
     * @return 导出记录
     */
    @PreAuthorize("@ss.hasPermi('gis:print:export')")
    @Log(title = "出图归档", businessType = BusinessType.EXPORT)
    @PostMapping("/archive")
    public AjaxResult archive(@RequestBody Map<String, Object> body) {
        String fileName = body.get("fileName") == null ? null : String.valueOf(body.get("fileName"));
        String data = body.get("base64Data") == null ? null : String.valueOf(body.get("base64Data"));
        String params = body.get("paramsJson") == null ? null : String.valueOf(body.get("paramsJson"));
        GisExportRecord r = printService.archiveImage(fileName, data, params, getUsername());
        return success(r);
    }

    /**
     * 分页查询导出记录。
     *
     * @param pageNum  页码
     * @param pageSize 条数
     * @return 分页结果
     */
    @PreAuthorize("@ss.hasPermi('gis:print:list')")
    @GetMapping("/export/page")
    public AjaxResult exportPage(@RequestParam(defaultValue = "1") int pageNum,
                                 @RequestParam(defaultValue = "20") int pageSize) {
        return success(printService.pageExports(getUsername(), pageNum, pageSize));
    }
}
