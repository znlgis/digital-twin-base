package com.ruoyi.gis.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.search.SearchExportService;
import com.ruoyi.gis.search.SearchService;
import com.ruoyi.gis.search.SpatialSearchService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 空间检索接口（API-701 ~ API-710，WBS-P401）。
 *
 * <p>依据：详细设计表 6-7。八类检索 + 导出 + 转图层 + 区划树。</p>
 *
 * @author 项目实施组
 */
@RestController
@RequestMapping("/gis/search")
public class SearchController extends BaseController {

    private final SearchService searchService;
    private final SpatialSearchService spatialSearchService;
    private final SearchExportService exportService;

    public SearchController(SearchService searchService,
                            SpatialSearchService spatialSearchService,
                            SearchExportService exportService) {
        this.searchService = searchService;
        this.spatialSearchService = spatialSearchService;
        this.exportService = exportService;
    }

    /**
     * 道路与地名检索（API-701）。
     *
     * @param keyword 关键词
     * @param type    road / place
     * @param adcode  行政区编码
     * @return 检索结果
     */
    @PreAuthorize("@ss.hasPermi('gis:search:place')")
    @GetMapping("/place")
    public AjaxResult place(@RequestParam String keyword,
                            @RequestParam(required = false) String type,
                            @RequestParam(required = false) String adcode) {
        return success(searchService.searchPlace(keyword, type, adcode));
    }

    /**
     * 系统数据检索（API-702）。
     *
     * @param body 请求体（theme / conditions / layerIds）
     * @return 检索结果
     */
    @PreAuthorize("@ss.hasPermi('gis:search:business')")
    @PostMapping("/business")
    public AjaxResult business(@RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> conds = body.get("conditions") instanceof List
                ? (List<Map<String, Object>>) body.get("conditions") : List.of();
        return success(spatialSearchService.searchBusiness(
                str(body.get("theme")), conds, longList(body.get("layerIds"))));
    }

    /**
     * 关键词模糊检索（API-703）。
     *
     * @param keyword 关键词
     * @param scope   layer / feature / asset
     * @return 分组结果
     */
    @PreAuthorize("@ss.hasPermi('gis:search:fuzzy')")
    @GetMapping("/fuzzy")
    public AjaxResult fuzzy(@RequestParam String keyword,
                            @RequestParam(required = false) String scope) {
        return success(searchService.searchFuzzy(keyword, scope));
    }

    /**
     * 行政区划统计（API-704）。
     *
     * @param adcode   区划编码
     * @param layerIds 图层 ID（可选，逗号分隔）
     * @return 统计结果
     */
    @PreAuthorize("@ss.hasPermi('gis:search:region')")
    @GetMapping("/region")
    public AjaxResult region(@RequestParam String adcode,
                             @RequestParam(required = false) String layerIds) {
        return success(searchService.regionStats(adcode, parseIds(layerIds)));
    }

    /**
     * 绘制范围检索（API-705）。
     *
     * @param body 请求体（wkt / relation / layerIds）
     * @return 检索结果
     */
    @PreAuthorize("@ss.hasPermi('gis:search:within')")
    @PostMapping("/within")
    public AjaxResult within(@RequestBody Map<String, Object> body) {
        return success(spatialSearchService.searchWithin(
                str(body.get("wkt")), str(body.get("relation")), longList(body.get("layerIds"))));
    }

    /**
     * 叠加关联检索（API-706）。
     *
     * @param body 请求体（primaryLayerId / relatedLayerIds / joinType）
     * @return 关联结果
     */
    @PreAuthorize("@ss.hasPermi('gis:search:overlay')")
    @PostMapping("/overlay")
    public AjaxResult overlay(@RequestBody Map<String, Object> body) {
        Object pid = body.get("primaryLayerId");
        if (pid == null) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "primaryLayerId 不能为空");
        }
        return success(spatialSearchService.searchOverlay(
                Long.parseLong(String.valueOf(pid)),
                longList(body.get("relatedLayerIds")), str(body.get("joinType"))));
    }

    /**
     * 缓冲区检索（API-707）。
     *
     * @param body 请求体（core / radius / layerIds）
     * @return 检索结果
     */
    @PreAuthorize("@ss.hasPermi('gis:search:buffer')")
    @PostMapping("/buffer")
    public AjaxResult buffer(@RequestBody Map<String, Object> body) {
        Object radius = body.get("radius");
        Double r = radius == null ? null : Double.parseDouble(String.valueOf(radius));
        Object core = body.get("core");
        String coreText;
        if (core instanceof Map<?, ?> m) {
            coreText = com.alibaba.fastjson2.JSON.toJSONString(m);
        } else {
            coreText = str(core);
        }
        return success(spatialSearchService.searchBuffer(
                coreText, r, longList(body.get("layerIds"))));
    }

    /**
     * 结果导出（API-708）。
     *
     * @param body 请求体（queryType / query / format）
     * @return 导出文件信息
     */
    @PreAuthorize("@ss.hasPermi('gis:search:export')")
    @Log(title = "检索结果导出", businessType = BusinessType.EXPORT)
    @PostMapping("/export")
    public AjaxResult export(@RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        Map<String, Object> query = body.get("query") instanceof Map
                ? (Map<String, Object>) body.get("query") : Map.of();
        return success(exportService.export(
                str(body.get("queryType")), query, str(body.get("format"))));
    }

    /**
     * 结果转图层（API-709）。
     *
     * @param body 请求体（queryType / query / layerName / layerCode）
     * @return 新图层信息
     */
    @PreAuthorize("@ss.hasPermi('gis:search:toLayer')")
    @Log(title = "检索结果转图层", businessType = BusinessType.INSERT)
    @PostMapping("/to-layer")
    public AjaxResult toLayer(@RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        Map<String, Object> query = body.get("query") instanceof Map
                ? (Map<String, Object>) body.get("query") : Map.of();
        return success(exportService.toLayer(
                str(body.get("queryType")), query,
                str(body.get("layerName")), str(body.get("layerCode")), getUsername()));
    }

    /**
     * 行政区划树（API-710）。
     *
     * @param parentCode 父级编码（空取省级）
     * @return 区划树
     */
    @PreAuthorize("@ss.hasPermi('gis:search:region')")
    @GetMapping("/region/tree")
    public AjaxResult regionTree(@RequestParam(required = false) String parentCode) {
        return success(searchService.regionTree(parentCode));
    }

    /**
     * 字符串取值。
     *
     * @param v 值
     * @return 字符串或 null
     */
    private String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    /**
     * 取 Long 列表。
     *
     * @param v 值
     * @return 列表
     */
    private List<Long> longList(Object v) {
        if (!(v instanceof List<?> list)) return List.of();
        List<Long> out = new java.util.ArrayList<>();
        for (Object o : list) {
            try {
                out.add(Long.parseLong(String.valueOf(o)));
            } catch (NumberFormatException ignored) {
                // 跳过
            }
        }
        return out;
    }

    /**
     * 解析逗号分隔的 ID。
     *
     * @param s 字符串
     * @return ID 列表
     */
    private List<Long> parseIds(String s) {
        if (s == null || s.isBlank()) return List.of();
        List<Long> out = new java.util.ArrayList<>();
        for (String p : s.split(",")) {
            try {
                out.add(Long.parseLong(p.trim()));
            } catch (NumberFormatException ignored) {
                // 跳过
            }
        }
        return out;
    }
}
