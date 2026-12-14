package com.ruoyi.gis.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.gis.domain.GisFeatureVo;
import com.ruoyi.gis.service.GisFeatureService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 要素接口（API-501 ~ API-507）。
 *
 * <p>依据：详细设计 §6.9。批量保存采用"版本号 + 部分成功"策略：
 * 逐条返回结果，冲突（5004）与失败逐条报出，<b>不整批回滚</b>——
 * 批量标绘时用户不希望一个坏点导致整批白画。</p>
 *
 * @author 项目实施组
 */
@RestController
@RequestMapping("/gis/feature")
public class GisFeatureController extends BaseController {

    private final GisFeatureService featureService;
    private final com.ruoyi.gis.service.FeatureExportService exportService;

    public GisFeatureController(GisFeatureService featureService,
                                com.ruoyi.gis.service.FeatureExportService exportService) {
        this.featureService = featureService;
        this.exportService = exportService;
    }

    /**
     * 导出要素（API-506）。
     *
     * @param body 请求体（layerId + format）
     * @return 导出文件信息（相对路径，不暴露绝对路径）
     */
    @PreAuthorize("@ss.hasPermi('gis:feature:export')")
    @Log(title = "GIS要素导出", businessType = BusinessType.EXPORT)
    @PostMapping("/export")
    public AjaxResult export(@RequestBody Map<String, Object> body) {
        Long layerId = toLong(body.get("layerId"));
        if (layerId == null) {
            return AjaxResult.error(1004, "layerId 不能为空");
        }
        String format = body.get("format") == null ? "GEOJSON" : String.valueOf(body.get("format"));
        return success(exportService.export(layerId, format));
    }

    /**
     * 几何质量校验（API-507）。
     *
     * @param body 请求体（layerId）
     * @return 校验结果（阻断数/警告数/修复数/明细）
     */
    @PreAuthorize("@ss.hasPermi('gis:feature:query')")
    @PostMapping("/validate")
    public AjaxResult validate(@RequestBody Map<String, Object> body) {
        Long layerId = toLong(body.get("layerId"));
        if (layerId == null) {
            return AjaxResult.error(1004, "layerId 不能为空");
        }
        return success(featureService.validateGeometry(layerId));
    }

    /**
     * 批量保存要素（API-501）。
     *
     * @param body 请求体（layerId + features）
     * @return 部分成功结果
     */
    @PreAuthorize("@ss.hasPermi('gis:feature:edit')")
    @Log(title = "GIS要素", businessType = BusinessType.UPDATE)
    @PostMapping("/batch")
    public AjaxResult batch(@RequestBody Map<String, Object> body) {
        Long layerId = toLong(body.get("layerId"));
        if (layerId == null) {
            return AjaxResult.error(1004, "layerId 不能为空");
        }
        Object raw = body.get("features");
        List<GisFeatureVo> features = raw == null ? List.of()
                : com.alibaba.fastjson2.JSON.parseArray(
                        com.alibaba.fastjson2.JSON.toJSONString(raw), GisFeatureVo.class);
        if (features.isEmpty()) {
            return AjaxResult.error(1004, "features 不能为空");
        }
        return success(featureService.batchSave(layerId, features));
    }

    /**
     * 分页查询要素（API-502）。
     *
     * @param layerId  图层 ID
     * @param pageNum  页码
     * @param pageSize 每页条数
     * @return 要素列表
     */
    @PreAuthorize("@ss.hasPermi('gis:feature:list')")
    @GetMapping("/page")
    public AjaxResult page(@RequestParam Long layerId,
                           @RequestParam(defaultValue = "1") int pageNum,
                           @RequestParam(defaultValue = "20") int pageSize) {
        if (pageSize > 200) {
            return AjaxResult.error(1005, "pageSize 上限为 200");
        }
        int offset = Math.max(0, (Math.max(1, pageNum) - 1) * Math.max(1, pageSize));
        return success(featureService.page(layerId, pageSize, offset));
    }

    /**
     * 按 UUID 查询要素（API-503）。
     *
     * @param layerId     图层 ID
     * @param featureUuid 要素 UUID
     * @return 要素
     */
    @PreAuthorize("@ss.hasPermi('gis:feature:query')")
    @GetMapping("/{layerId}/{featureUuid}")
    public AjaxResult getInfo(@PathVariable Long layerId, @PathVariable String featureUuid) {
        return success(featureService.getByUuid(layerId, featureUuid));
    }

    /**
     * 更新单条要素（API-504）。
     *
     * <p>与 API-501 批量保存的区别：这里是**单条定点更新**，语义是「改这一个」，
     * 前端属性表单保存走这条；批量接口用于标绘批量落库。
     * 走同一条 {@code batchSave} 管道（op=UPDATE），不另写一套 SQL。</p>
     *
     * @param body 请求体（layerId + featureUuid + geometry/properties）
     * @return 保存结果
     */
    @PreAuthorize("@ss.hasPermi('gis:feature:edit')")
    @Log(title = "GIS要素", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult update(@RequestBody Map<String, Object> body) {
        Long layerId = toLong(body.get("layerId"));
        if (layerId == null) {
            return AjaxResult.error(1004, "layerId 不能为空");
        }
        Object uuid = body.get("featureUuid");
        if (uuid == null || String.valueOf(uuid).isBlank()) {
            return AjaxResult.error(1004, "featureUuid 不能为空");
        }
        GisFeatureVo vo = new GisFeatureVo();
        vo.setOp("UPDATE");
        vo.setFeatureUuid(String.valueOf(uuid));
        Object geom = body.get("geometry");
        if (geom instanceof Map<?, ?> m) {
            vo.setGeometry(new java.util.LinkedHashMap<>((Map<String, Object>) m));
        }
        Object props = body.get("properties");
        if (props instanceof Map<?, ?> m) {
            vo.setProperties(new java.util.LinkedHashMap<>((Map<String, Object>) m));
        }
        return success(featureService.batchSave(layerId, List.of(vo)));
    }

    /**
     * 删除要素（API-505）。
     *
     * @param layerId     图层 ID
     * @param featureUuid 要素 UUID
     * @return 结果
     */
    @PreAuthorize("@ss.hasPermi('gis:feature:edit')")
    @Log(title = "GIS要素", businessType = BusinessType.DELETE)
    @DeleteMapping("/{layerId}/{featureUuid}")
    public AjaxResult remove(@PathVariable Long layerId, @PathVariable String featureUuid) {
        return toAjax(featureService.delete(layerId, featureUuid));
    }

    /**
     * 转换数字（容错）。
     *
     * @param v 值
     * @return Long 或 null
     */
    private Long toLong(Object v) {
        if (v == null) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}