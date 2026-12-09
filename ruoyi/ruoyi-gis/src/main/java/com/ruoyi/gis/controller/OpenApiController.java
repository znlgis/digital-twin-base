package com.ruoyi.gis.controller;

import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisLayer;
import com.ruoyi.gis.open.OpenApiAppService;
import com.ruoyi.gis.open.OpenApiSignatureService;
import com.ruoyi.gis.search.SearchService;
import com.ruoyi.gis.search.SpatialSearchService;
import com.ruoyi.gis.service.GisFeatureService;
import com.ruoyi.gis.service.GisLayerService;
import com.ruoyi.gis.service.GisTaskService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 开放接口（API-901 ~ API-906，WBS-P403）。
 *
 * <p>依据：详细设计 §6.12。供上层专题系统调用，采用 AppKey + HMAC-SHA256 签名，
 * <b>不使用用户 JWT</b>。鉴权由 {@link com.ruoyi.gis.open.OpenApiInterceptor} 统一完成，
 * 本控制器只负责业务逻辑。</p>
 *
 * <h3>与内部接口的差异</h3>
 * <ul>
 *   <li>不使用 {@code @PreAuthorize}（没有用户上下文），权限由 appKey 的 scopes 控制</li>
 *   <li>响应结构统一为 {@code {code, msg, data}}，与内部接口一致，便于调用方统一处理</li>
 *   <li>限流 100 QPS/应用（§6.12），超限 429 + 1011</li>
 * </ul>
 *
 * @author 项目实施组
 */
@RestController
@RequestMapping("/api/open/v1")
public class OpenApiController extends BaseController {

    private static final Logger log = LoggerFactory.getLogger(OpenApiController.class);

    private final OpenApiAppService appService;
    private final OpenApiSignatureService signatureService;
    private final GisLayerService layerService;
    private final GisFeatureService featureService;
    private final GisTaskService taskService;
    private final SearchService searchService;
    private final SpatialSearchService spatialSearchService;

    public OpenApiController(OpenApiAppService appService,
                             OpenApiSignatureService signatureService,
                             GisLayerService layerService,
                             GisFeatureService featureService,
                             GisTaskService taskService,
                             SearchService searchService,
                             SpatialSearchService spatialSearchService) {
        this.appService = appService;
        this.signatureService = signatureService;
        this.layerService = layerService;
        this.featureService = featureService;
        this.taskService = taskService;
        this.searchService = searchService;
        this.spatialSearchService = spatialSearchService;
    }

    /**
     * 获取访问令牌（API-901）。
     *
     * <p>换取短期令牌供后续调用使用。令牌本身仍走签名校验，
     * 只是把 5 分钟有效期延长成一次会话有效期，减少重复签名开销。</p>
     *
     * @param request 请求（appKey 已由拦截器校验）
     * @return 令牌
     */
    @PostMapping("/auth/token")
    public AjaxResult token(HttpServletRequest request) {
        String appKey = request.getHeader("X-App-Key");
        var app = appService.findEnabled(appKey);
        if (app == null) {
            throw new GisBizException(GisErrorCode.APP_SIGNATURE_INVALID, "应用不存在或已停用");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("appKey", appKey);
        result.put("appName", app.getAppName());
        // 令牌有效期 2 小时；实际鉴权仍以签名为准，令牌只用于标识调用方
        result.put("expiresIn", 7200);
        result.put("token", signatureService.sha256Hex(appKey + ":" + System.currentTimeMillis()));
        return success(result);
    }

    /**
     * 开放图层列表（API-902）。
     *
     * @param pageNum  页码
     * @param pageSize 条数
     * @return 图层列表
     */
    @GetMapping("/layers")
    public AjaxResult layers(@RequestParam(defaultValue = "1") int pageNum,
                             @RequestParam(defaultValue = "50") int pageSize) {
        if (pageSize > 200) {
            return AjaxResult.error(1005, "pageSize 上限为 200");
        }
        List<GisLayer> all = layerService.selectLayerList(null, null, null, "0");
        int pn = Math.max(1, pageNum);
        int ps = Math.max(1, pageSize);
        int from = (pn - 1) * ps;
        int to = Math.min(from + ps, all.size());
        List<Map<String, Object>> rows = new ArrayList<>();
        if (from < all.size()) {
            for (GisLayer l : all.subList(from, to)) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("layerId", l.getLayerId());
                m.put("layerName", l.getLayerName());
                m.put("layerCode", l.getLayerCode());
                m.put("layerType", l.getLayerType());
                m.put("geometryType", l.getGeometryType());
                m.put("srid", l.getSrid());
                m.put("featureCount", l.getFeatureCount());
                m.put("isPublic", l.getIsPublic());
                rows.add(m);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rows", rows);
        result.put("total", all.size());
        result.put("pageNum", pn);
        result.put("pageSize", ps);
        return success(result);
    }

    /**
     * 开放要素查询（API-903）。
     *
     * <p>支持 bbox 空间过滤（§6.12 代码 6-13）。</p>
     *
     * @param layerId  图层 ID
     * @param bbox     范围 minX,minY,maxX,maxY
     * @param pageNum  页码
     * @param pageSize 条数
     * @return 要素列表
     */
    @GetMapping("/layers/{layerId}/features")
    public AjaxResult features(@PathVariable Long layerId,
                               @RequestParam(required = false) String bbox,
                               @RequestParam(defaultValue = "1") int pageNum,
                               @RequestParam(defaultValue = "50") int pageSize) {
        if (pageSize > 200) {
            return AjaxResult.error(1005, "pageSize 上限为 200");
        }
        int pn = Math.max(1, pageNum);
        int ps = Math.max(1, pageSize);
        if (bbox != null && !bbox.isBlank()) {
            // 带 bbox 走空间检索（复用 API-705 的实现）
            String[] parts = bbox.split(",");
            if (parts.length != 4) {
                throw new GisBizException(GisErrorCode.PARAM_INVALID,
                        "bbox 格式应为 minX,minY,maxX,maxY");
            }
            String wkt = "POLYGON((" + parts[0] + " " + parts[1] + ","
                    + parts[2] + " " + parts[1] + ","
                    + parts[2] + " " + parts[3] + ","
                    + parts[0] + " " + parts[3] + ","
                    + parts[0] + " " + parts[1] + "))";
            Map<String, Object> hit = spatialSearchService.searchWithin(
                    wkt, "intersects", List.of(layerId));
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items = (List<Map<String, Object>>) hit.get("items");
            int from = Math.min(items.size(), (pn - 1) * ps);
            int to = Math.min(items.size(), from + ps);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("rows", items.subList(from, to));
            result.put("total", items.size());
            result.put("pageNum", pn);
            result.put("pageSize", ps);
            return success(result);
        }
        var features = featureService.page(layerId, ps, (pn - 1) * ps);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rows", features);
        result.put("total", features.size());
        result.put("pageNum", pn);
        result.put("pageSize", ps);
        return success(result);
    }

    /**
     * 开放空间查询（API-904）。
     *
     * @param body 请求体（wkt / relation / layerIds）
     * @return 查询结果
     */
    @PostMapping("/spatial/query")
    public AjaxResult spatialQuery(@RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        List<Long> layerIds = new ArrayList<>();
        if (body.get("layerIds") instanceof List<?> list) {
            for (Object o : list) {
                try {
                    layerIds.add(Long.parseLong(String.valueOf(o)));
                } catch (NumberFormatException ignored) {
                    // 跳过非法值
                }
            }
        }
        Map<String, Object> hit = spatialSearchService.searchWithin(
                str(body.get("wkt")), str(body.get("relation")), layerIds);
        return success(hit);
    }

    /**
     * 开放任务创建（API-905）。
     *
     * @param body 请求体（taskType / paramsJson）
     * @return 任务 ID
     */
    @PostMapping("/tasks")
    public AjaxResult createTask(@RequestBody Map<String, Object> body) {
        String taskType = str(body.get("taskType"));
        if (taskType == null || taskType.isBlank()) {
            throw new GisBizException(GisErrorCode.PARAM_MISSING, "taskType 不能为空");
        }
        String paramsJson = str(body.get("paramsJson"));
        if (paramsJson == null) {
            paramsJson = com.alibaba.fastjson2.JSON.toJSONString(
                    body.getOrDefault("params", Map.of()));
        }
        com.ruoyi.gis.domain.GisTask task = new com.ruoyi.gis.domain.GisTask();
        task.setTaskType(taskType);
        task.setParamsJson(paramsJson);
        task.setCreateBy("openapi");
        Long taskId = taskService.create(task);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("taskId", taskId);
        result.put("taskType", taskType);
        result.put("status", "PENDING");
        return success(result);
    }

    /**
     * 开放任务查询（API-906）。
     *
     * @param taskId 任务 ID
     * @return 任务状态
     */
    @GetMapping("/tasks/{taskId}")
    public AjaxResult task(@PathVariable Long taskId) {
        var t = taskService.getById(taskId);
        if (t == null) {
            throw new GisBizException(GisErrorCode.TASK_NOT_FOUND, "任务不存在：" + taskId);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("taskId", t.getTaskId());
        result.put("taskType", t.getTaskType());
        result.put("status", t.getStatus());
        result.put("progress", t.getProgress());
        result.put("currentStep", t.getCurrentStep());
        result.put("errorCode", t.getErrorCode());
        result.put("message", t.getMessage());
        return success(result);
    }

    /**
     * 健康检查（不需要签名，供调用方探活）。
     *
     * @return ok
     */
    @GetMapping("/health")
    public AjaxResult health() {
        return AjaxResult.success("ok");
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
}
