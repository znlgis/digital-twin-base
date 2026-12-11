package com.ruoyi.gis.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.gis.domain.GisBasemap;
import com.ruoyi.gis.service.GisBasemapService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 底图配置接口。
 *
 * <p>为什么单独一组接口：底图管理此前完全没有，底图地址硬编码在前端与部署脚本里，
 * 现场换瓦片服务要改代码重新发版。这里把它变成可配置数据。</p>
 *
 * <p>权限分层：{@code /gis/basemap/default} 与 {@code /gis/basemap/list} 对门户开放
 * （门户只需要只读、且只需要默认底图）；增删改是管理动作，单独权限串。</p>
 *
 * @author 项目实施组
 */
@RestController
@RequestMapping("/gis/basemap")
public class GisBasemapController extends BaseController {

    private final GisBasemapService basemapService;

    public GisBasemapController(GisBasemapService basemapService) {
        this.basemapService = basemapService;
    }

    /**
     * 查询默认底图（门户首屏用）。
     *
     * @return 默认底图；未配置时 data 为 null，门户回退到部署侧样式
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:list')")
    @GetMapping("/default")
    public AjaxResult defaultBasemap() {
        return success(basemapService.selectDefaultBasemap());
    }

    /**
     * 查询底图列表。
     *
     * <p>门户只拿启用项（{@code ?enabled=true}），管理端拿全部。</p>
     *
     * @param enabled 是否只看启用项
     * @return 底图列表
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:list')")
    @GetMapping("/list")
    public AjaxResult list(
            @org.springframework.web.bind.annotation.RequestParam(required = false, defaultValue = "false") boolean enabled) {
        return success(basemapService.selectBasemapList(enabled));
    }

    /**
     * 新增底图（管理端）。
     *
     * @param basemap 底图
     * @return 底图 ID
     */
    @PreAuthorize("@ss.hasPermi('gis:basemap:add')")
    @Log(title = "底图", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult add(@RequestBody GisBasemap basemap) {
        basemap.setCreateBy(getUsername());
        return success(basemapService.insertBasemap(basemap));
    }

    /**
     * 修改底图（管理端）。
     *
     * @param basemap 底图
     * @return 结果
     */
    @PreAuthorize("@ss.hasPermi('gis:basemap:edit')")
    @Log(title = "底图", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult edit(@RequestBody GisBasemap basemap) {
        basemap.setUpdateBy(getUsername());
        return toAjax(basemapService.updateBasemap(basemap));
    }

    /**
     * 删除底图（管理端）。
     *
     * @param basemapId 底图 ID
     * @return 结果
     */
    @PreAuthorize("@ss.hasPermi('gis:basemap:remove')")
    @Log(title = "底图", businessType = BusinessType.DELETE)
    @DeleteMapping("/{basemapId}")
    public AjaxResult remove(@PathVariable Long basemapId) {
        return toAjax(basemapService.deleteBasemap(basemapId));
    }
}
