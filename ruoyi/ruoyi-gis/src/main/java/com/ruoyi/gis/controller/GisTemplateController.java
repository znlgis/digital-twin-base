package com.ruoyi.gis.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.gis.domain.GisFeatureTemplate;
import com.ruoyi.gis.service.GisTemplateService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * 属性模板接口（API-508 ~ API-510）。
 *
 * @author 项目实施组
 */
@RestController
@RequestMapping("/gis/template")
public class GisTemplateController extends BaseController {

    private final GisTemplateService templateService;

    public GisTemplateController(GisTemplateService templateService) {
        this.templateService = templateService;
    }

    /** 分页查询模板（API-508） */
    @PreAuthorize("@ss.hasPermi('gis:template:list')")
    @GetMapping("/page")
    public AjaxResult page(@RequestParam(defaultValue = "1") int pageNum,
                           @RequestParam(defaultValue = "20") int pageSize) {
        return success(templateService.page(pageNum, pageSize));
    }

    /** 新增模板（API-509） */
    @PreAuthorize("@ss.hasPermi('gis:template:add')")
    @Log(title = "属性模板", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult add(@RequestBody GisFeatureTemplate template) {
        return success(templateService.insert(template, getUsername()));
    }

    /** 修改模板（API-510）—— 字段变更走新增版本 */
    @PreAuthorize("@ss.hasPermi('gis:template:edit')")
    @Log(title = "属性模板", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult edit(@RequestBody GisFeatureTemplate template) {
        return success(templateService.updateTemplate(template, getUsername()));
    }
}
