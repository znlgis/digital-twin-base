package com.ruoyi.gis.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.gis.domain.GisLayerPermission;
import com.ruoyi.gis.service.GisLayerPermissionService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * 图层权限接口（API-113 扩展，§5.3.6）。
 *
 * <p>三类授权对象（USER / ROLE / DEPT）× 三级权限（READ / EDIT / MANAGE）。</p>
 *
 * @author 项目实施组
 */
@RestController
@RequestMapping("/gis/layer/permission")
public class GisLayerPermissionController extends BaseController {

    private final GisLayerPermissionService permissionService;

    public GisLayerPermissionController(GisLayerPermissionService permissionService) {
        this.permissionService = permissionService;
    }

    /**
     * 查询图层的授权列表。
     *
     * @param layerId 图层 ID
     * @return 授权列表
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:query')")
    @GetMapping("/{layerId}")
    public AjaxResult list(@PathVariable Long layerId) {
        return success(permissionService.listByLayer(layerId));
    }

    /**
     * 新增/覆盖授权。
     *
     * @param perm 授权
     * @return 授权 ID
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:edit')")
    @Log(title = "图层权限", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult grant(@RequestBody GisLayerPermission perm) {
        return success(permissionService.grant(perm, getUsername()));
    }

    /**
     * 撤销授权。
     *
     * @param permId 授权 ID
     * @return 结果
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:edit')")
    @Log(title = "图层权限", businessType = BusinessType.DELETE)
    @DeleteMapping("/{permId}")
    public AjaxResult revoke(@PathVariable Long permId) {
        return toAjax(permissionService.revoke(permId));
    }
}
