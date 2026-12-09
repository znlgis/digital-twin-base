package com.ruoyi.gis.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.gis.domain.GisBookmark;
import com.ruoyi.gis.service.GisBookmarkService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * 地图书签接口（API-601 ~ API-605）。
 *
 * <p>依据：详细设计 §6.10。书签保存视图状态 JSON，与地图工程文件结构兼容。</p>
 *
 * @author 项目实施组
 */
@RestController
@RequestMapping("/gis/bookmark")
public class GisBookmarkController extends BaseController {

    private final GisBookmarkService bookmarkService;

    public GisBookmarkController(GisBookmarkService bookmarkService) {
        this.bookmarkService = bookmarkService;
    }

    /** 分页查询书签（API-601） */
    @PreAuthorize("@ss.hasPermi('gis:bookmark:list')")
    @GetMapping("/page")
    public AjaxResult page(@RequestParam(defaultValue = "1") int pageNum,
                           @RequestParam(defaultValue = "20") int pageSize) {
        return success(bookmarkService.page(getUserId(), getDeptId(), pageNum, pageSize));
    }

    /** 查询书签详情（API-602） */
    @PreAuthorize("@ss.hasPermi('gis:bookmark:query')")
    @GetMapping("/{bookmarkId}")
    public AjaxResult getInfo(@PathVariable Long bookmarkId) {
        return success(bookmarkService.getById(bookmarkId, getUserId()));
    }

    /** 新增书签（API-603） */
    @PreAuthorize("@ss.hasPermi('gis:bookmark:add')")
    @Log(title = "地图书签", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult add(@RequestBody GisBookmark bookmark) {
        return success(bookmarkService.insert(bookmark, getUserId(), getDeptId(), getUsername()));
    }

    /** 修改书签（API-604） */
    @PreAuthorize("@ss.hasPermi('gis:bookmark:edit')")
    @Log(title = "地图书签", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult edit(@RequestBody GisBookmark bookmark) {
        return toAjax(bookmarkService.update(bookmark, getUserId()));
    }

    /** 删除书签（API-605） */
    @PreAuthorize("@ss.hasPermi('gis:bookmark:remove')")
    @Log(title = "地图书签", businessType = BusinessType.DELETE)
    @DeleteMapping("/{bookmarkId}")
    public AjaxResult remove(@PathVariable Long bookmarkId) {
        return toAjax(bookmarkService.delete(bookmarkId, getUserId()));
    }
}
