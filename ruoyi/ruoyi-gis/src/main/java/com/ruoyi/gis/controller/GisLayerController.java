package com.ruoyi.gis.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.gis.domain.GisLayer;
import com.ruoyi.gis.domain.GisLayerCatalog;
import com.ruoyi.gis.service.GisLayerPublishService;
import com.ruoyi.gis.service.GisLayerService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * 图层与目录接口（API-101 ~ API-113）。
 *
 * <p>依据：详细设计 §6.5。权限串与接口总表一一对应（§6.4 约束）。</p>
 *
 * @author 项目实施组
 */
@RestController
@RequestMapping("/gis")
public class GisLayerController extends BaseController {

    private final GisLayerService layerService;
    private final GisLayerPublishService layerPublishService;

    public GisLayerController(GisLayerService layerService, GisLayerPublishService layerPublishService) {
        this.layerService = layerService;
        this.layerPublishService = layerPublishService;
    }

    /* ---------------------------------------------------------- 目录 */

    /**
     * 查询目录树（API-101）。
     *
     * @return 树形目录
     */
    @PreAuthorize("@ss.hasPermi('gis:catalog:list')")
    @GetMapping("/catalog/tree")
    public AjaxResult catalogTree() {
        return success(layerService.selectCatalogTree());
    }

    /**
     * 新增目录（API-102）。
     *
     * @param catalog 目录
     * @return 目录 ID
     */
    @PreAuthorize("@ss.hasPermi('gis:catalog:add')")
    @Log(title = "图层目录", businessType = BusinessType.INSERT)
    @PostMapping("/catalog")
    public AjaxResult addCatalog(@RequestBody GisLayerCatalog catalog) {
        return success(layerService.insertCatalog(catalog));
    }

    /**
     * 修改目录（API-103）。
     *
     * @param catalog 目录
     * @return 结果
     */
    @PreAuthorize("@ss.hasPermi('gis:catalog:edit')")
    @Log(title = "图层目录", businessType = BusinessType.UPDATE)
    @PutMapping("/catalog")
    public AjaxResult updateCatalog(@RequestBody GisLayerCatalog catalog) {
        return toAjax(layerService.updateCatalog(catalog));
    }

    /**
     * 删除目录（API-104）。
     *
     * @param catalogId 目录 ID
     * @return 结果
     */
    @PreAuthorize("@ss.hasPermi('gis:catalog:remove')")
    @Log(title = "图层目录", businessType = BusinessType.DELETE)
    @DeleteMapping("/catalog/{catalogId}")
    public AjaxResult delCatalog(@PathVariable Long catalogId) {
        return toAjax(layerService.deleteCatalog(catalogId));
    }

    /* ---------------------------------------------------------- 图层 */

    /**
     * 查询图层列表（API-105）。
     *
     * @param catalogId 目录 ID
     * @param layerName 名称
     * @param layerType 类型
     * @param status    状态
     * @return 图层列表
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:list')")
    @GetMapping("/layer/page")
    public AjaxResult layerList(@RequestParam(required = false) Long catalogId,
                                @RequestParam(required = false) String layerName,
                                @RequestParam(required = false) String layerType,
                                @RequestParam(required = false) String status) {
        // 权限过滤在服务端完成：前端裁剪只是显示层，直接调 API 仍能拿到数据
        return success(layerService.selectLayerListFiltered(catalogId, layerName, layerType, status,
                getUserId(), currentRoleIds(), getDeptId(), isAdminUser()));
    }

    /**
     * 当前用户角色 ID 列表。
     *
     * @return 角色 ID
     */
    private java.util.List<Long> currentRoleIds() {
        try {
            var loginUser = getLoginUser();
            if (loginUser == null || loginUser.getUser() == null) {
                return java.util.List.of();
            }
            var roles = loginUser.getUser().getRoles();
            if (roles == null) {
                return java.util.List.of();
            }
            java.util.List<Long> ids = new java.util.ArrayList<>();
            for (var r : roles) {
                if (r.getRoleId() != null) {
                    ids.add(r.getRoleId());
                }
            }
            return ids;
        } catch (RuntimeException e) {
            // 未登录或上下文缺失时按无角色处理（权限判定会走默认拒绝）
            return java.util.List.of();
        }
    }

    /**
     * 是否管理员（userId == 1，RuoYi 约定）。
     *
     * @return true 表示管理员
     */
    private boolean isAdminUser() {
        return getUserId() != null && getUserId() == 1L;
    }

    /**
     * 批量调整图层顺序（管理端拖拽排序）。
     *
     * <p>门户树的层内顺序来自这里：管理端拖完即生效，门户刷新后一致。
     * 门户自身不做回写（拖拽仅本会话生效），避免用户误改生产配置。</p>
     *
     * @param body 请求体 {"layerIds": [1,2,3], "sortOrders": [0,1,2]}
     * @return 影响行数
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:edit')")
    @Log(title = "图层排序", businessType = BusinessType.UPDATE)
    @PutMapping("/layer/sort")
    public AjaxResult sortLayers(@RequestBody java.util.Map<String, Object> body) {
        Long[] layerIds = toLongArray(body.get("layerIds"));
        Integer[] sortOrders = toIntArray(body.get("sortOrders"));
        return toAjax(layerService.updateLayerSort(layerIds, sortOrders));
    }

    /**
     * 批量调整目录顺序（管理端拖拽排序）。
     *
     * @param body 请求体 {"catalogIds": [1,2,3], "sortOrders": [0,1,2]}
     * @return 影响行数
     */
    @PreAuthorize("@ss.hasPermi('gis:catalog:edit')")
    @Log(title = "目录排序", businessType = BusinessType.UPDATE)
    @PutMapping("/catalog/sort")
    public AjaxResult sortCatalogs(@RequestBody java.util.Map<String, Object> body) {
        Long[] catalogIds = toLongArray(body.get("catalogIds"));
        Integer[] sortOrders = toIntArray(body.get("sortOrders"));
        return toAjax(layerService.updateCatalogSort(catalogIds, sortOrders));
    }

    /**
     * 把请求体里的数组转成 Long[]。
     *
     * <p>用 Map 接请求体而不是定义 DTO：只有一个字段的两个数组，
     * 为它新增一个类不划算，而且 JSON 反序列化失败时统一走参数校验。</p>
     *
     * @param raw 原始值
     * @return Long 数组（可能为 null）
     */
    private Long[] toLongArray(Object raw) {
        if (!(raw instanceof java.util.List<?> list)) {
            return null;
        }
        Long[] arr = new Long[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Object v = list.get(i);
            arr[i] = v == null ? null : Long.valueOf(String.valueOf(v));
        }
        return arr;
    }

    /**
     * 把请求体里的数组转成 Integer[]。
     *
     * @param raw 原始值
     * @return Integer 数组（可能为 null）
     */
    private Integer[] toIntArray(Object raw) {
        if (!(raw instanceof java.util.List<?> list)) {
            return null;
        }
        Integer[] arr = new Integer[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Object v = list.get(i);
            arr[i] = v == null ? null : Integer.valueOf(String.valueOf(v));
        }
        return arr;
    }

    /**
     * 查询图层详情（API-106）。
     *
     * @param layerId 图层 ID
     * @return 图层
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:query')")
    @GetMapping("/layer/{layerId}")
    public AjaxResult layerInfo(@PathVariable Long layerId) {
        return success(layerService.selectLayerById(layerId));
    }

    /**
     * 查询图层有效服务地址（前端加载用）。
     *
     * @param layerId 图层 ID
     * @return 服务地址列表
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:query')")
    @GetMapping("/layer/{layerId}/services")
    public AjaxResult layerServices(@PathVariable Long layerId) {
        return success(layerService.selectServiceUrls(layerId));
    }

    /**
     * 新增图层（API-107）。
     *
     * @param layer 图层
     * @return 图层 ID
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:add')")
    @Log(title = "图层", businessType = BusinessType.INSERT)
    @PostMapping("/layer")
    public AjaxResult addLayer(@RequestBody GisLayer layer) {
        return success(layerService.insertLayer(layer));
    }

    /**
     * 修改图层（API-108）。
     *
     * @param layer 图层
     * @return 结果
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:edit')")
    @Log(title = "图层", businessType = BusinessType.UPDATE)
    @PutMapping("/layer")
    public AjaxResult updateLayer(@RequestBody GisLayer layer) {
        return toAjax(layerService.updateLayer(layer));
    }

    /**
     * 逻辑删除图层（API-109）。
     *
     * @param layerId 图层 ID
     * @return 结果
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:remove')")
    @Log(title = "图层", businessType = BusinessType.DELETE)
    @DeleteMapping("/layer/{layerId}")
    public AjaxResult delLayer(@PathVariable Long layerId) {
        return toAjax(layerService.deleteLayer(layerId));
    }

    /**
     * 启用/停用图层（API-112）。
     *
     * @param layerId 图层 ID
     * @param status  状态
     * @return 结果
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:edit')")
    @Log(title = "图层", businessType = BusinessType.UPDATE)
    @PutMapping("/layer/{layerId}/status")
    public AjaxResult updateStatus(@PathVariable Long layerId, @RequestParam String status) {
        return toAjax(layerService.updateLayerStatus(layerId, status));
    }

    /**
     * 发布图层（API-110）。
     *
     * <p>只提交异步任务，不同步切瓦片；返回 taskId 由前端轮询。
     * 发布记录由任务处理器写入，见 {@code GisLayerPublishService} 类注释。</p>
     *
     * @param layerId 图层 ID
     * @return taskId 与服务类型
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:publish')")
    @Log(title = "图层发布", businessType = BusinessType.UPDATE)
    @PostMapping("/layer/{layerId}/publish")
    public AjaxResult publish(@PathVariable Long layerId) {
        return success(layerPublishService.publish(layerId, getUsername()));
    }

    /**
     * 发布记录列表（API-111）。
     *
     * @param layerId 图层 ID
     * @return 记录列表（时间倒序，offlineTime 为空表示当前有效）
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:query')")
    @GetMapping("/layer/{layerId}/publish")
    public AjaxResult publishRecords(@PathVariable Long layerId) {
        return success(layerPublishService.records(layerId));
    }
}