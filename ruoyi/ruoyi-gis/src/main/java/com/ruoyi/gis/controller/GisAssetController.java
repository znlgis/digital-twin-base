package com.ruoyi.gis.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.gis.domain.GisDataAsset;
import com.ruoyi.gis.domain.GisExportRecord;
import com.ruoyi.gis.service.GisAssetService;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.nio.file.Path;

/**
 * 数据资产与导出产物（API-205 ~ API-207、API-610）。
 *
 * <p>依据：详细设计 §6.6 上传与资产接口、§6.10 出图导出。</p>
 *
 * <p><b>为什么不把下载合并进打印接口</b>：导出产物可能是 PDF、PNG、GeoJSON、SHP zip，
 * 一律走文件流响应；与打印模板的 JSON CRUD 混在一个 Controller 里会让
 * 前端拦截器把二进制响应当 JSON 解析（历史缺陷 #17 的同型问题）。</p>
 *
 * @author 项目实施组
 */
@RestController
@RequestMapping("/gis")
public class GisAssetController extends BaseController {

    private final GisAssetService assetService;

    public GisAssetController(GisAssetService assetService) {
        this.assetService = assetService;
    }

    /**
     * 分页查询资产（API-205）。
     *
     * @param assetName 名称模糊（可选）
     * @param assetType 类型（可选）
     * @param pageNum   页码
     * @param pageSize  每页条数
     * @return 分页结果
     */
    @PreAuthorize("@ss.hasPermi('gis:asset:list')")
    @GetMapping("/asset/page")
    public AjaxResult page(@RequestParam(required = false) String assetName,
                           @RequestParam(required = false) String assetType,
                           @RequestParam(defaultValue = "1") int pageNum,
                           @RequestParam(defaultValue = "20") int pageSize) {
        return success(assetService.page(assetName, assetType, pageNum, pageSize));
    }

    /**
     * 资产详情（API-206）。
     *
     * @param assetId 资产 ID
     * @return 资产
     */
    @PreAuthorize("@ss.hasPermi('gis:asset:query')")
    @GetMapping("/asset/{assetId}")
    public AjaxResult getInfo(@PathVariable Long assetId) {
        return success(assetService.getById(assetId));
    }

    /**
     * 删除资产（API-207）。
     *
     * <p>仅逻辑删除记录，物理文件由清理任务按引用计数回收——
     * 立刻删文件会让引用它的图层与任务在同一秒内坏掉。</p>
     *
     * @param assetId 资产 ID
     * @return 结果
     */
    @PreAuthorize("@ss.hasPermi('gis:asset:remove')")
    @Log(title = "数据资产", businessType = BusinessType.DELETE)
    @DeleteMapping("/asset/{assetId}")
    public AjaxResult remove(@PathVariable Long assetId) {
        return toAjax(assetService.delete(assetId));
    }

    /**
     * 下载导出产物（API-610）。
     *
     * <p>导出文件落在 {@code {gis.data.root}/exports/yyyy/MM/} 下，不在 RuoYi 的
     * {@code /profile} 静态目录里，所以必须由接口以流的方式给出，
     * 不能指望 nginx 直接映射（这也正是 API-610 存在的理由）。</p>
     *
     * @param exportId 导出记录 ID
     * @return 文件流
     */
    @PreAuthorize("@ss.hasPermi('gis:print:query')")
    @GetMapping("/print/export/{exportId}")
    public ResponseEntity<Resource> downloadExport(@PathVariable Long exportId) {
        GisExportRecord record = assetService.getExport(exportId);
        Path file = assetService.resolveExportFile(record);
        Resource resource = new FileSystemResource(file);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + record.getFileName() + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(resource);
    }
}
