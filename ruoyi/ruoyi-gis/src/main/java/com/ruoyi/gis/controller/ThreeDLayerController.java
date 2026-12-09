package com.ruoyi.gis.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.gis.three.ThreeDLayerService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 三维图层接口（WBS-P202 / P206 / P212）。
 *
 * @author 项目实施组
 */
@RestController
@RequestMapping("/gis/3d")
public class ThreeDLayerController extends BaseController {

    private final ThreeDLayerService threeDService;

    public ThreeDLayerController(ThreeDLayerService threeDService) {
        this.threeDService = threeDService;
    }

    /**
     * 三维图层列表（P206）。
     *
     * @return 图层列表
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:list')")
    @GetMapping("/layers")
    public AjaxResult list() {
        return success(threeDService.listThreeDLayers());
    }

    /**
     * 登记三维图层元数据（P202，§8.6 步骤 8）。
     *
     * @param layerId 图层 ID
     * @param body    元数据
     * @return 结果
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:edit')")
    @Log(title = "三维图层元数据", businessType = BusinessType.UPDATE)
    @PutMapping("/layers/{layerId}/metadata")
    public AjaxResult registerMetadata(@PathVariable Long layerId, @RequestBody Map<String, Object> body) {
        return toAjax(threeDService.registerMetadata(layerId, body));
    }

    /**
     * 检查 3D Tiles 可加载性（P212 异常处理与降级）。
     *
     * @param layerCode 图层编码
     * @return 检查结果
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:query')")
    @GetMapping("/layers/{layerCode}/check")
    public AjaxResult check(@PathVariable String layerCode) {
        return success(threeDService.checkTileset(layerCode));
    }

    /**
     * BIM 楼层列表（§8.7 表 8-11）。
     *
     * @param layerId 图层 ID
     * @return 楼层列表
     */
    @PreAuthorize("@ss.hasPermi('gis:layer:query')")
    @GetMapping("/layers/{layerId}/floors")
    public AjaxResult floors(@PathVariable Long layerId) {
        return success(threeDService.listFloors(layerId));
    }
}
