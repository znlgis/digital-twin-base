package com.ruoyi.emg.controller;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.emg.domain.dto.EmgMemberAddDto;
import com.ruoyi.emg.domain.dto.EmgMemberKickDto;
import com.ruoyi.emg.domain.dto.EmgMemberPermDto;
import com.ruoyi.emg.service.EmgMemberService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 成员接口控制器（API-E201—E206）。
 *
 * <p>依据：详设 V1.0 §6.4 表 6-6/6-7。类级路径带房间号变量，与 {@link EmgRoomController}
 * 的 {@code /api/emg/room/{roomNo}} 并存不冲突：后者只处理「房间本体」，
 * 前者的子路径 {@code /member}、{@code /presence} 由本类接管。</p>
 *
 * <p><b>为什么在线状态单独一个接口</b>：成员列表与在线状态的数据源不同——前者以库为准、
 * 后者以在线集合为准（§6.4「接口返回时与数据库状态做一次合并」）。合在一个接口里会让
 * 「只要在线数」的轮询把成员列表一起拉一遍，实时面板的轮询成本会翻倍。</p>
 *
 * <p>数据源在入口层声明为 slave（PostgreSQL），理由见 {@link EmgRoomController} 的类注释。</p>
 *
 * @author 项目实施组
 */
@RestController
@DataSource(DataSourceType.SLAVE)
@RequestMapping("/api/emg/room/{roomNo}")
public class EmgMemberController extends BaseController {

    private final EmgMemberService memberService;

    /**
     * 构造控制器。
     *
     * @param memberService 成员服务
     */
    public EmgMemberController(EmgMemberService memberService) {
        this.memberService = memberService;
    }

    /**
     * 成员列表（API-E201）。
     *
     * @param roomNo 房间号
     * @return 成员列表
     */
    @PreAuthorize("@ss.hasPermi('emg:member:list')")
    @GetMapping("/member")
    public AjaxResult list(@PathVariable String roomNo) {
        return success(memberService.list(roomNo, SecurityUtils.getUserId()));
    }

    /**
     * 批量添加成员（API-E202）。
     *
     * @param roomNo 房间号
     * @param dto    入参
     * @return 实际新增数量
     */
    @PreAuthorize("@ss.hasPermi('emg:member:add')")
    @Log(title = "应急房间成员", businessType = BusinessType.INSERT)
    @PostMapping("/member")
    public AjaxResult add(@PathVariable String roomNo, @Valid @RequestBody EmgMemberAddDto dto) {
        return success(memberService.add(roomNo, dto, SecurityUtils.getUserId()));
    }

    /**
     * 调整成员权限（API-E203）。
     *
     * @param roomNo 房间号
     * @param userId 目标用户 ID
     * @param dto    入参
     * @return 新权限与生效序号
     */
    @PreAuthorize("@ss.hasPermi('emg:member:edit')")
    @Log(title = "应急房间成员", businessType = BusinessType.UPDATE)
    @PutMapping("/member/{userId}/perm")
    public AjaxResult changePerm(@PathVariable String roomNo, @PathVariable Long userId,
                                 @Valid @RequestBody EmgMemberPermDto dto) {
        return success(memberService.changePerm(roomNo, userId, dto, SecurityUtils.getUserId()));
    }

    /**
     * 移除成员（API-E204）。
     *
     * @param roomNo 房间号
     * @param userId 目标用户 ID
     * @return 成功响应
     */
    @PreAuthorize("@ss.hasPermi('emg:member:remove')")
    @Log(title = "应急房间成员", businessType = BusinessType.DELETE)
    @DeleteMapping("/member/{userId}")
    public AjaxResult remove(@PathVariable String roomNo, @PathVariable Long userId) {
        memberService.remove(roomNo, userId, SecurityUtils.getUserId());
        return success();
    }

    /**
     * 踢出成员（API-E205）。
     *
     * @param roomNo 房间号
     * @param userId 目标用户 ID
     * @param dto    入参（含原因）
     * @return 成功响应
     */
    @PreAuthorize("@ss.hasPermi('emg:member:edit')")
    @Log(title = "应急房间成员", businessType = BusinessType.DELETE)
    @PostMapping("/member/{userId}/kick")
    public AjaxResult kick(@PathVariable String roomNo, @PathVariable Long userId,
                           @Valid @RequestBody(required = false) EmgMemberKickDto dto) {
        memberService.kick(roomNo, userId, dto, SecurityUtils.getUserId());
        return success();
    }

    /**
     * 在线状态（API-E206）。
     *
     * @param roomNo 房间号
     * @return 在线人数与游标
     */
    @PreAuthorize("@ss.hasPermi('emg:member:list')")
    @GetMapping("/presence")
    public AjaxResult presence(@PathVariable String roomNo) {
        return success(memberService.presence(roomNo, SecurityUtils.getUserId()));
    }
}
