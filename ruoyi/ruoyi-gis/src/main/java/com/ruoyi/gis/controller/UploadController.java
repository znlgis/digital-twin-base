package com.ruoyi.gis.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.gis.domain.GisUploadChunk;
import com.ruoyi.gis.upload.UploadService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 上传接口（API-201 ~ API-204）。
 *
 * <p>依据：详细设计 §6.6 与 §9.4。八个校验步骤全部在 Service 内完成，
 * 控制器只做参数接收与响应包装。</p>
 *
 * @author 项目实施组
 */
@RestController
@RequestMapping("/gis/upload")
public class UploadController extends BaseController {

    private final UploadService uploadService;

    public UploadController(UploadService uploadService) {
        this.uploadService = uploadService;
    }

    /**
     * 单文件上传（API-201）。
     *
     * @param file      文件
     * @param assetType 资产类型（可选，按扩展名推断）
     * @return 资产信息
     */
    @PreAuthorize("@ss.hasPermi('gis:asset:upload')")
    @Log(title = "GIS文件上传", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult upload(@RequestParam("file") MultipartFile file,
                             @RequestParam(required = false) String assetType) {
        UploadService.UploadResult r = uploadService.upload(file, assetType, getUsername());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("assetId", r.getAssetId());
        data.put("assetName", r.getAssetName());
        data.put("assetType", r.getAssetType());
        data.put("fileSize", r.getFileSize());
        data.put("fileMd5", r.getFileMd5());
        data.put("reused", r.isReused());
        if (r.isReused()) {
            data.put("message", "相同文件已存在，已复用资产（避免重复存储）");
        }
        return success(data);
    }

    /**
     * 分片上传初始化（API-202）。
     *
     * @param body 请求体（fileName/fileSize/chunkSize/fileMd5）
     * @return 分片会话信息
     */
    @PreAuthorize("@ss.hasPermi('gis:asset:upload')")
    @PostMapping("/chunk/init")
    public AjaxResult initChunk(@RequestBody Map<String, Object> body) {
        String fileName = body.get("fileName") == null ? null : String.valueOf(body.get("fileName"));
        Object sizeObj = body.get("fileSize");
        if (sizeObj == null) {
            return AjaxResult.error(1004, "fileSize 不能为空");
        }
        long fileSize;
        try {
            fileSize = Long.parseLong(String.valueOf(sizeObj));
        } catch (NumberFormatException e) {
            return AjaxResult.error(1009, "fileSize 非法");
        }
        Long chunkSize = null;
        if (body.get("chunkSize") != null) {
            try {
                chunkSize = Long.parseLong(String.valueOf(body.get("chunkSize")));
            } catch (NumberFormatException ignored) {
                // 用默认值
            }
        }
        String fileMd5 = body.get("fileMd5") == null ? null : String.valueOf(body.get("fileMd5"));

        GisUploadChunk chunk = uploadService.initChunk(fileName, fileSize, chunkSize, fileMd5, getUsername());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("uploadId", chunk.getUploadId());
        data.put("chunkTotal", chunk.getChunkTotal());
        data.put("chunkDone", chunk.getChunkDone());
        data.put("chunkSize", chunk.getChunkSize());
        data.put("chunkBitmap", chunk.getChunkBitmap());
        return success(data);
    }

    /**
     * 上传分片（API-203）。
     *
     * @param uploadId   上传 ID
     * @param chunkIndex 分片索引（0 基）
     * @param file       分片数据
     * @return 进度
     */
    @PreAuthorize("@ss.hasPermi('gis:asset:upload')")
    @PostMapping("/chunk")
    public AjaxResult uploadChunk(@RequestParam String uploadId,
                                  @RequestParam int chunkIndex,
                                  @RequestParam("file") MultipartFile file) {
        GisUploadChunk chunk = uploadService.uploadChunk(uploadId, chunkIndex, file);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("received", chunk.getChunkDone());
        data.put("chunkTotal", chunk.getChunkTotal());
        data.put("chunkBitmap", chunk.getChunkBitmap());
        return success(data);
    }

    /**
     * 合并分片（API-204）。
     *
     * @param body 请求体（uploadId/fileMd5）
     * @return 资产信息
     */
    @PreAuthorize("@ss.hasPermi('gis:asset:upload')")
    @Log(title = "GIS分片合并", businessType = BusinessType.INSERT)
    @PostMapping("/chunk/merge")
    public AjaxResult mergeChunks(@RequestBody Map<String, Object> body) {
        String uploadId = body.get("uploadId") == null ? null : String.valueOf(body.get("uploadId"));
        if (uploadId == null || uploadId.isBlank()) {
            return AjaxResult.error(1004, "uploadId 不能为空");
        }
        String fileMd5 = body.get("fileMd5") == null ? null : String.valueOf(body.get("fileMd5"));
        UploadService.UploadResult r = uploadService.mergeChunks(uploadId, fileMd5, getUsername());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("assetId", r.getAssetId());
        data.put("assetName", r.getAssetName());
        data.put("fileSize", r.getFileSize());
        data.put("fileMd5", r.getFileMd5());
        data.put("reused", r.isReused());
        return success(data);
    }
}
