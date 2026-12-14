package com.ruoyi.gis.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.gis.domain.GisTask;
import com.ruoyi.gis.service.GisImportService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 数据上图与三维转换的专用入口（API-301 ~ API-309）。
 *
 * <p>依据：详细设计 §6.4 接口总表。这 9 个入口**全部只做一件事**：校验必需参数、
 * 归一化参数名、提交异步任务并返回 taskId。真正的解析与入库在各 Handler 里。</p>
 *
 * <h3>为什么既有通用 /gis/task 还要这 9 个入口</h3>
 * <p>通用入口要求前端自己拼 taskType 与 paramsJson（{@code assetPath} / {@code srcPath}
 * 这类内部字段名），等于把任务实现细节暴露给前端；一旦 Handler 改参数名，
 * 前端静默失效。专用入口把「前端字段」翻译成「Handler 字段」，
 * 参数改名只改这里，前端契约不动。这也是详设把它们单列编号的原因。</p>
 *
 * @author 项目实施组
 */
@RestController
@RequestMapping("/gis")
public class GisImportController extends BaseController {

    private final GisImportService importService;

    public GisImportController(GisImportService importService) {
        this.importService = importService;
    }

    /**
     * 解析 SHP 元信息（API-301）。
     *
     * <p>只读元信息（图层名单、要素数、坐标系、编码），不入库；
     * 前端据此让用户选图层与目标坐标系，再调 API-302 真正导入。</p>
     *
     * @param body 请求体（assetId / srcPath）
     * @return 元信息
     */
    @PreAuthorize("@ss.hasPermi('gis:asset:query')")
    @PostMapping("/shp/inspect")
    public AjaxResult inspectShp(@RequestBody Map<String, Object> body) {
        return success(importService.inspectShp(body));
    }

    /**
     * SHP 上图入库（API-302）。
     *
     * @param body 请求体（srcPath / targetTable / layerCode / srid / encoding）
     * @return taskId
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:add')")
    @Log(title = "SHP 上图", businessType = BusinessType.INSERT)
    @PostMapping("/shp/import")
    public AjaxResult importShp(@RequestBody Map<String, Object> body) {
        return success(importService.submitShpImport(body, getUsername()));
    }

    /**
     * 解析 CAD 元信息（API-303）。
     *
     * @param body 请求体（assetId / srcPath）
     * @return 元信息（图层名单、实体数、范围）
     */
    @PreAuthorize("@ss.hasPermi('gis:asset:query')")
    @PostMapping("/cad/inspect")
    public AjaxResult inspectCad(@RequestBody Map<String, Object> body) {
        return success(importService.inspectCad(body));
    }

    /**
     * CAD 配准上图（API-304）。
     *
     * @param body 请求体（srcPath / targetTable / layerCode / srid / affine）
     * @return taskId
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:add')")
    @Log(title = "CAD 配准", businessType = BusinessType.INSERT)
    @PostMapping("/cad/import")
    public AjaxResult importCad(@RequestBody Map<String, Object> body) {
        return success(importService.submitCadImport(body, getUsername()));
    }

    /**
     * 解析影像元信息（API-305）。
     *
     * @param body 请求体（assetId / srcPath）
     * @return 元信息（尺寸、波段、坐标系、范围）
     */
    @PreAuthorize("@ss.hasPermi('gis:asset:query')")
    @PostMapping("/raster/inspect")
    public AjaxResult inspectRaster(@RequestBody Map<String, Object> body) {
        return success(importService.inspectRaster(body));
    }

    /**
     * 影像处理与发布（API-306）。
     *
     * @param body 请求体（srcPath / layerCode / srid / resampling）
     * @return taskId
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:add')")
    @Log(title = "影像处理", businessType = BusinessType.INSERT)
    @PostMapping("/raster/process")
    public AjaxResult processRaster(@RequestBody Map<String, Object> body) {
        return success(importService.submitRasterProcess(body, getUsername()));
    }

    /**
     * OSGB 转 3D Tiles（API-307）。
     *
     * @param body 请求体（assetPath / layerCode / srs）
     * @return taskId
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:add')")
    @Log(title = "倾斜摄影转换", businessType = BusinessType.INSERT)
    @PostMapping("/3dtiles/convert")
    public AjaxResult convert3dTiles(@RequestBody Map<String, Object> body) {
        return success(importService.submitOsgbConvert(body, getUsername()));
    }

    /**
     * BIM 转换（API-308）。
     *
     * @param body 请求体（assetPath / layerCode）
     * @return taskId
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:add')")
    @Log(title = "BIM 转换", businessType = BusinessType.INSERT)
    @PostMapping("/bim/convert")
    public AjaxResult convertBim(@RequestBody Map<String, Object> body) {
        return success(importService.submitBimConvert(body, getUsername()));
    }

    /**
     * 地形瓦片生成（API-309）。
     *
     * @param body 请求体（demPath / outputDir）
     * @return taskId
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:add')")
    @Log(title = "地形瓦片", businessType = BusinessType.INSERT)
    @PostMapping("/terrain/build")
    public AjaxResult buildTerrain(@RequestBody Map<String, Object> body) {
        return success(importService.submitTerrainBuild(body, getUsername()));
    }
}
