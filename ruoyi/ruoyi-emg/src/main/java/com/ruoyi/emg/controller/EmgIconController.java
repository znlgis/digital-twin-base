package com.ruoyi.emg.controller;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.emg.domain.dto.EmgIconImportDto;
import com.ruoyi.emg.domain.dto.EmgIconUpsertDto;
import com.ruoyi.emg.domain.vo.EmgIconFileVo;
import com.ruoyi.emg.library.EmgIconService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

/**
 * 图标接口控制器（API-E501—E508）。
 *
 * <p>依据：详设 V1.0 §6.7 表 6-12。上传接受两种形态：</p>
 * <ul>
 *   <li><b>multipart</b>（推荐）：字段 {@code file} + iconName/iconCode/categoryId/keywords，
 *       适合拖拽上传；</li>
 *   <li><b>JSON</b>：字段 {@code svgText} 或 {@code pngBase64}，适合脚本与批量工具
 *       （它们没有 multipart 客户端）。</li>
 * </ul>
 * <p>两种形态最终都落到服务的同一入口，校验与落库只有一份实现。</p>
 *
 * <h3>文件流为什么用 ResponseEntity</h3>
 * <p>E508 要回二进制与 Content-Type，AjaxResult 只能包 JSON。用 ResponseEntity 直接回
 * {@code application/octet-stream} 或 {@code image/svg+xml}，浏览器与前端 {@code <img>}
 * 都能直接使用，不需要先 base64 再解码。</p>
 *
 * @author 项目实施组
 */
@RestController
@DataSource(DataSourceType.SLAVE)
@RequestMapping("/api/emg/icon")
public class EmgIconController extends BaseController {

    private final EmgIconService iconService;

    /**
     * 构造控制器。
     *
     * @param iconService 图标服务
     */
    public EmgIconController(EmgIconService iconService) {
        this.iconService = iconService;
    }

    /**
     * 图标分类树（E501）。
     *
     * @return 分类树
     */
    @PreAuthorize("@ss.hasPermi('emg:icon:list')")
    @GetMapping("/catalog/tree")
    public AjaxResult catalogTree() {
        return success(iconService.catalogTree(SecurityUtils.getUserId()));
    }

    /**
     * 图标分页（E502）。
     *
     * @param categoryId 分类筛选
     * @param keyword    关键词
     * @param status     状态
     * @param pageNum    页码
     * @param pageSize   每页条数
     * @return 分页结果
     */
    @PreAuthorize("@ss.hasPermi('emg:icon:list')")
    @GetMapping("/page")
    public AjaxResult page(@RequestParam(required = false) Long categoryId,
                           @RequestParam(required = false) String keyword,
                           @RequestParam(required = false) String status,
                           @RequestParam(required = false) Integer pageNum,
                           @RequestParam(required = false) Integer pageSize) {
        return success(iconService.page(categoryId, keyword, status, pageNum, pageSize,
                SecurityUtils.getUserId()));
    }

    /**
     * 上传图标（E503，multipart）。
     *
     * @param file       文件（SVG 或 PNG）
     * @param iconName   名称
     * @param iconCode   编码
     * @param categoryId 分类 ID
     * @param keywords   关键词
     * @return 图标视图
     */
    @PreAuthorize("@ss.hasPermi('emg:icon:add')")
    @Log(title = "图标库", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult upload(@RequestParam("file") MultipartFile file,
                             @RequestParam String iconName,
                             @RequestParam String iconCode,
                             @RequestParam Long categoryId,
                             @RequestParam(required = false) String keywords) {
        return success(iconService.upload(iconName, iconCode, categoryId, keywords, readBytes(file),
                file.getContentType(), SecurityUtils.getUserId()));
    }

    /**
     * 上传图标（E503，JSON 形态，便于脚本与批量工具）。
     *
     * @param body 含 svgText 或 pngBase64 与元数据
     * @return 图标视图
     */
    @PreAuthorize("@ss.hasPermi('emg:icon:add')")
    @Log(title = "图标库", businessType = BusinessType.INSERT)
    @PostMapping("/json")
    public AjaxResult uploadJson(@RequestBody Map<String, Object> body) {
        String svgText = body.get("svgText") == null ? null : String.valueOf(body.get("svgText"));
        String pngBase64 = body.get("pngBase64") == null ? null : String.valueOf(body.get("pngBase64"));
        byte[] content;
        String contentType;
        if (svgText != null && !svgText.isBlank()) {
            content = svgText.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            contentType = "image/svg+xml";
        } else if (pngBase64 != null && !pngBase64.isBlank()) {
            try {
                content = java.util.Base64.getDecoder().decode(pngBase64.trim());
            } catch (IllegalArgumentException e) {
                throw new com.ruoyi.emg.domain.exception.EmgBizException(
                        com.ruoyi.emg.domain.exception.EmgErrorCode.TRANSPORT_FILE_INVALID,
                        "pngBase64 内容非法");
            }
            contentType = "image/png";
        } else {
            throw new com.ruoyi.emg.domain.exception.EmgBizException(
                    com.ruoyi.emg.domain.exception.EmgErrorCode.PARAM_INVALID,
                    "svgText 与 pngBase64 至少提供一个");
        }
        Long categoryId = body.get("categoryId") == null ? null
                : Long.valueOf(String.valueOf(body.get("categoryId")));
        return success(iconService.upload(String.valueOf(body.get("iconName")),
                String.valueOf(body.get("iconCode")), categoryId,
                body.get("keywords") == null ? null : String.valueOf(body.get("keywords")),
                content, contentType, SecurityUtils.getUserId()));
    }

    /**
     * 更新图标元数据（E504）。
     *
     * @param id  图标 ID
     * @param dto 入参
     * @return 图标视图
     */
    @PreAuthorize("@ss.hasPermi('emg:icon:edit')")
    @Log(title = "图标库", businessType = BusinessType.UPDATE)
    @PutMapping("/{id}")
    public AjaxResult update(@PathVariable Long id, @RequestBody EmgIconUpsertDto dto) {
        return success(iconService.update(id, dto, SecurityUtils.getUserId()));
    }

    /**
     * 删除图标（E505）。
     *
     * @param id 图标 ID
     * @return 删除结果
     */
    @PreAuthorize("@ss.hasPermi('emg:icon:remove')")
    @Log(title = "图标库", businessType = BusinessType.DELETE)
    @DeleteMapping("/{id}")
    public AjaxResult delete(@PathVariable Long id) {
        return success(iconService.delete(id, SecurityUtils.getUserId()));
    }

    /**
     * 关键词检索（E506）。
     *
     * @param keyword    关键词
     * @param categoryId 分类筛选
     * @param pageNum    页码
     * @param pageSize   每页条数
     * @return 分页结果
     */
    @PreAuthorize("@ss.hasPermi('emg:icon:list')")
    @GetMapping("/search")
    public AjaxResult search(@RequestParam String keyword,
                             @RequestParam(required = false) Long categoryId,
                             @RequestParam(required = false) Integer pageNum,
                             @RequestParam(required = false) Integer pageSize) {
        return success(iconService.search(keyword, categoryId, pageNum, pageSize,
                SecurityUtils.getUserId()));
    }

    /**
     * 批量导入（E507）。
     *
     * @param dto 清单
     * @return 导入结果
     */
    @PreAuthorize("@ss.hasPermi('emg:icon:add')")
    @Log(title = "图标库", businessType = BusinessType.IMPORT)
    @PostMapping("/import")
    public AjaxResult importIcons(@RequestBody EmgIconImportDto dto) {
        return success(iconService.importIcons(dto, SecurityUtils.getUserId()));
    }

    /**
     * 图标文件流（E508）。
     *
     * @param id 图标 ID
     * @return 二进制响应
     */
    @PreAuthorize("@ss.hasPermi('emg:icon:query')")
    @GetMapping("/{id}/file")
    public ResponseEntity<byte[]> file(@PathVariable Long id) {
        EmgIconFileVo file = iconService.file(id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(file.contentType()));
        headers.setContentLength(file.content().length);
        headers.set(HttpHeaders.CONTENT_DISPOSITION,
                "inline; filename=\"" + file.fileName() + "\"");
        return new ResponseEntity<>(file.content(), headers, org.springframework.http.HttpStatus.OK);
    }

    /**
     * 读取上传文件字节。
     *
     * @param file 上传文件
     * @return 字节
     */
    private byte[] readBytes(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new com.ruoyi.emg.domain.exception.EmgBizException(
                    com.ruoyi.emg.domain.exception.EmgErrorCode.TRANSPORT_FILE_INVALID, "图标文件不能为空");
        }
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new com.ruoyi.emg.domain.exception.EmgBizException(
                    com.ruoyi.emg.domain.exception.EmgErrorCode.TRANSPORT_FILE_INVALID, "读取图标文件失败", e);
        }
    }
}
