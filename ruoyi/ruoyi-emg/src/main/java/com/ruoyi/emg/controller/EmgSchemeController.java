package com.ruoyi.emg.controller;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.emg.domain.dto.EmgSchemeArchiveDto;
import com.ruoyi.emg.domain.dto.EmgSchemeMaterializeDto;
import com.ruoyi.emg.domain.dto.EmgSchemeQueryDto;
import com.ruoyi.emg.domain.dto.EmgSchemeRestoreDto;
import com.ruoyi.emg.domain.dto.EmgSchemeShareDto;
import com.ruoyi.emg.domain.vo.EmgSchemePageVo;
import com.ruoyi.emg.scheme.EmgSchemeService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 方案接口控制器（API-E701—E712）。
 *
 * <p>依据：详设 V1.0 §6.8 表 6-14。路径按「方案 → 子资源」组织：版本、发布、共享、
 * 导出、物化、回放都是方案的子资源或动作，因此只有一个控制器。</p>
 *
 * <h3>为什么 E708 用 POST 之外的 GET</h3>
 * <p>表 6-16 的检索条件里有 {@code status} 多选与 {@code timeRange} 区间，用 GET + 多值参数
 * 在 RuoYi 的参数绑定下要拼成字符串再拆，容易与前端约定不一致。这里用 GET 并让状态以
 * 逗号分隔传入（{@code statuses=PUBLISHED,SHARED}），既保持「检索是只读」的语义，
 * 也避免为一次查询新建 DTO 之外的请求体。</p>
 *
 * @author 项目实施组
 */
@RestController
@DataSource(DataSourceType.SLAVE)
@RequestMapping("/api/emg/scheme")
public class EmgSchemeController extends BaseController {

    private final EmgSchemeService schemeService;

    /**
     * 构造控制器。
     *
     * @param schemeService 方案服务
     */
    public EmgSchemeController(EmgSchemeService schemeService) {
        this.schemeService = schemeService;
    }

    /**
     * 归档生成版本（E701）。
     *
     * @param dto 入参
     * @return 归档结果
     */
    @PreAuthorize("@ss.hasPermi('emg:scheme:add')")
    @Log(title = "标绘方案", businessType = BusinessType.INSERT)
    @PostMapping("/archive")
    public AjaxResult archive(@RequestBody EmgSchemeArchiveDto dto) {
        return success(schemeService.archive(dto, SecurityUtils.getUserId(), resolveDeptId(),
                resolveOperatorName()));
    }

    /**
     * 版本列表（E702）。
     *
     * @param schemeId 方案 ID
     * @return 版本列表
     */
    @PreAuthorize("@ss.hasPermi('emg:scheme:list')")
    @GetMapping("/{schemeId}/version")
    public AjaxResult versions(@PathVariable Long schemeId) {
        return success(schemeService.versions(schemeId, SecurityUtils.getUserId(), resolveDeptId()));
    }

    /**
     * 版本详情（E703）。
     *
     * @param schemeId  方案 ID
     * @param versionNo 版本号
     * @return 版本详情
     */
    @PreAuthorize("@ss.hasPermi('emg:scheme:query')")
    @GetMapping("/{schemeId}/version/{versionNo}")
    public AjaxResult versionDetail(@PathVariable Long schemeId, @PathVariable Integer versionNo) {
        return success(schemeService.versionDetail(schemeId, versionNo, SecurityUtils.getUserId(),
                resolveDeptId()));
    }

    /**
     * 恢复为新版本（E704）。
     *
     * @param schemeId  方案 ID
     * @param versionNo 源版本号
     * @param dto       入参（可空）
     * @return 新版本信息
     */
    @PreAuthorize("@ss.hasPermi('emg:scheme:edit')")
    @Log(title = "标绘方案", businessType = BusinessType.UPDATE)
    @PostMapping("/{schemeId}/version/{versionNo}/restore")
    public AjaxResult restore(@PathVariable Long schemeId, @PathVariable Integer versionNo,
                              @RequestBody(required = false) EmgSchemeRestoreDto dto) {
        return success(schemeService.restore(schemeId, versionNo, dto, SecurityUtils.getUserId(),
                resolveOperatorName()));
    }

    /**
     * 发布方案（E705）。
     *
     * @param schemeId 方案 ID
     * @return 发布结果
     */
    @PreAuthorize("@ss.hasPermi('emg:scheme:publish')")
    @Log(title = "标绘方案", businessType = BusinessType.UPDATE)
    @PostMapping("/{schemeId}/publish")
    public AjaxResult publish(@PathVariable Long schemeId) {
        return success(schemeService.publish(schemeId, SecurityUtils.getUserId()));
    }

    /**
     * 共享方案（E706）。
     *
     * @param schemeId 方案 ID
     * @param dto      入参
     * @return 共享结果
     */
    @PreAuthorize("@ss.hasPermi('emg:scheme:share')")
    @Log(title = "标绘方案", businessType = BusinessType.UPDATE)
    @PostMapping("/{schemeId}/share")
    public AjaxResult share(@PathVariable Long schemeId, @RequestBody EmgSchemeShareDto dto) {
        return success(schemeService.share(schemeId, dto, SecurityUtils.getUserId()));
    }

    /**
     * 撤销共享（E707）。
     *
     * @param shareId 共享 ID
     * @return 撤销后的共享记录
     */
    @PreAuthorize("@ss.hasPermi('emg:scheme:share')")
    @Log(title = "标绘方案", businessType = BusinessType.UPDATE)
    @DeleteMapping("/share/{shareId}")
    public AjaxResult revoke(@PathVariable Long shareId) {
        return success(schemeService.revoke(shareId, SecurityUtils.getUserId()));
    }

    /**
     * 方案检索（E708）。
     *
     * <p>至少需要一个条件或 {@code mine=true}，否则返回 6001（见服务实现类注释）。</p>
     *
     * @param schemeName 名称前缀
     * @param eventType  事件类型
     * @param regionCode 区划码前缀
     * @param statuses   状态多选，逗号分隔
     * @param beginTime  创建时间起（ISO 8601）
     * @param endTime    创建时间止（ISO 8601）
     * @param createdBy  创建人
     * @param mine       仅看本人
     * @param pageNum    页码
     * @param pageSize   每页条数
     * @return 分页结果
     */
    @PreAuthorize("@ss.hasPermi('emg:scheme:list')")
    @GetMapping("/page")
    public AjaxResult page(@RequestParam(required = false) String schemeName,
                           @RequestParam(required = false) String eventType,
                           @RequestParam(required = false) String regionCode,
                           @RequestParam(required = false) String statuses,
                           @RequestParam(required = false) String beginTime,
                           @RequestParam(required = false) String endTime,
                           @RequestParam(required = false) Long createdBy,
                           @RequestParam(required = false) Boolean mine,
                           @RequestParam(required = false) Integer pageNum,
                           @RequestParam(required = false) Integer pageSize) {
        EmgSchemeQueryDto query = new EmgSchemeQueryDto(schemeName, eventType, regionCode,
                parseStatuses(statuses), parseTime(beginTime), parseTime(endTime), createdBy, mine,
                pageNum, pageSize);
        return success(schemeService.page(query, SecurityUtils.getUserId(), resolveDeptId()));
    }

    /**
     * 删除方案（E709）。
     *
     * @param schemeId 方案 ID
     * @return 删除结果
     */
    @PreAuthorize("@ss.hasPermi('emg:scheme:remove')")
    @Log(title = "标绘方案", businessType = BusinessType.DELETE)
    @DeleteMapping("/{schemeId}")
    public AjaxResult delete(@PathVariable Long schemeId) {
        return success(schemeService.delete(schemeId, SecurityUtils.getUserId()));
    }

    /**
     * 导出方案包（E710）。
     *
     * @param schemeId 方案 ID
     * @return 异步任务号
     */
    @PreAuthorize("@ss.hasPermi('emg:scheme:export')")
    @GetMapping("/{schemeId}/export")
    public AjaxResult export(@PathVariable Long schemeId) {
        return success(schemeService.export(schemeId, SecurityUtils.getUserId()));
    }

    /**
     * 物化为平台图层（E711）。
     *
     * @param schemeId 方案 ID
     * @param dto      入参（可空）
     * @return 物化结果
     */
    @PreAuthorize("@ss.hasPermi('emg:scheme:publish')")
    @Log(title = "标绘方案", businessType = BusinessType.UPDATE)
    @PostMapping("/{schemeId}/materialize")
    public AjaxResult materialize(@PathVariable Long schemeId,
                                  @RequestBody(required = false) EmgSchemeMaterializeDto dto) {
        return success(schemeService.materialize(schemeId, dto, SecurityUtils.getUserId()));
    }

    /**
     * 方案重放数据（E712）。
     *
     * @param schemeId 方案 ID
     * @param afterSeq 起始序号
     * @param pageSize 单页条数
     * @return 重放数据
     */
    @PreAuthorize("@ss.hasPermi('emg:scheme:query')")
    @GetMapping("/{schemeId}/replay")
    public AjaxResult replay(@PathVariable Long schemeId,
                             @RequestParam(required = false) Long afterSeq,
                             @RequestParam(required = false) Integer pageSize) {
        return success(schemeService.replay(schemeId, afterSeq, pageSize, SecurityUtils.getUserId(),
                resolveDeptId()));
    }

    /**
     * 解析逗号分隔的状态列表。
     *
     * @param statuses 入参
     * @return 列表；空返回 null
     */
    private java.util.List<String> parseStatuses(String statuses) {
        if (statuses == null || statuses.isBlank()) {
            return null;
        }
        java.util.List<String> result = new java.util.ArrayList<>();
        for (String item : statuses.split(",")) {
            if (!item.isBlank()) {
                result.add(item.trim());
            }
        }
        return result.isEmpty() ? null : result;
    }

    /**
     * 解析 ISO 8601 时间。
     *
     * @param value 入参
     * @return 时间；空返回 null
     */
    private java.time.OffsetDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return java.time.OffsetDateTime.parse(value.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new com.ruoyi.emg.domain.exception.EmgBizException(
                    com.ruoyi.emg.domain.exception.EmgErrorCode.TRANSPORT_TIME_RANGE_INVALID,
                    "时间格式应为 ISO 8601：" + value);
        }
    }

    /**
     * 取当前用户部门 ID（方案共享可见性用）。
     *
     * @return 部门 ID；取不到返回 null
     */
    private Long resolveDeptId() {
        try {
            var loginUser = SecurityUtils.getLoginUser();
            if (loginUser != null && loginUser.getUser() != null) {
                return loginUser.getUser().getDeptId();
            }
        } catch (RuntimeException e) {
            // 异步或非 Web 线程取不到登录态：按无部门处理（共享给部门的方案不可见，fail-closed）
        }
        return null;
    }

    /**
     * 取操作人展示名（审计与留痕用）。
     *
     * @return 非空姓名
     */
    private String resolveOperatorName() {
        try {
            var loginUser = SecurityUtils.getLoginUser();
            if (loginUser != null && loginUser.getUser() != null
                    && loginUser.getUser().getNickName() != null
                    && !loginUser.getUser().getNickName().isBlank()) {
                return loginUser.getUser().getNickName();
            }
        } catch (RuntimeException e) {
            // 非 Web 线程取不到登录态，退回用户名
        }
        return SecurityUtils.getUsername();
    }
}
