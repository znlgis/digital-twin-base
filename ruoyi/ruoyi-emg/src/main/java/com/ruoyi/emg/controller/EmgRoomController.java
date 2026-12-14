package com.ruoyi.emg.controller;

import com.ruoyi.common.annotation.DataSource;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.enums.DataSourceType;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.emg.domain.dto.EmgRoomCreateDto;
import com.ruoyi.emg.domain.dto.EmgRoomInviteDto;
import com.ruoyi.emg.domain.dto.EmgRoomJoinDto;
import com.ruoyi.emg.domain.dto.EmgRoomUpdateDto;
import com.ruoyi.emg.log.EmgRoomEventService;
import com.ruoyi.emg.service.EmgRoomService;
import jakarta.validation.Valid;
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

/**
 * 会话接口控制器（API-E101—E108 与补拉接口）。
 *
 * <p>依据：详设 V1.0 §6.3 表 6-3 与 §6.10 末段。本类只做三件事：取当前登录人、
 * 参数校验（注解）、把结果包进 RuoYi 统一响应；业务判断与数据源切换全部在 service 层。</p>
 *
 * <h3>为什么继承 BaseController</h3>
 * 平台的 {@code success(...)} 保证响应结构与其它模块一致（前端拦截器按此解析），
 * 也避免业务模块自定义一套响应体后又与平台拦截器对不上。</p>
 *
 * <h3>为什么权限串写在注解里而不是 service 里</h3>
 * 详设 §6.2 明确「权限串在管理端菜单与接口注解两处使用，二者不一致时以接口注解为准」。
 * 写在注解上可以被静态扫描核对，也不依赖调用方是否记得传权限。</p>
 *
 * <h3>为什么数据源声明在 Controller</h3>
 * 业务表在 PostgreSQL（slave），系统表在 MySQL（master）。平台切面在方法退出时
 * 无条件清空数据源上下文，若在每层 service 上都标注解，嵌套调用返回时会把外层上下文清掉，
 * 后续 mapper 就落回 master 并报表不存在。因此只在入口层声明一次，由同一线程内的
 * 所有服务与 mapper 继承；内部组件需要跨库时用 {@code EmgDataSourceContext} 显式切换。</p>
 *
 * @author 项目实施组
 */
@RestController
@DataSource(DataSourceType.SLAVE)
@RequestMapping("/api/emg/room")
public class EmgRoomController extends BaseController {

    private final EmgRoomService roomService;
    private final EmgRoomEventService eventService;

    /**
     * 构造控制器。
     *
     * @param roomService  会话服务
     * @param eventService 事件服务（补拉）
     */
    public EmgRoomController(EmgRoomService roomService, EmgRoomEventService eventService) {
        this.roomService = roomService;
        this.eventService = eventService;
    }

    /**
     * 创建房间（API-E101）。
     *
     * @param dto 建房入参
     * @return 房间号、主键与到期时间
     */
    @PreAuthorize("@ss.hasPermi('emg:room:add')")
    @Log(title = "应急房间", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult create(@Valid @RequestBody EmgRoomCreateDto dto) {
        Long userId = SecurityUtils.getUserId();
        String username = SecurityUtils.getUsername();
        Long deptId = resolveDeptId();
        return success(roomService.create(dto, userId, username, deptId));
    }

    /**
     * 房间详情（API-E102）。
     *
     * @param roomNo 房间号
     * @return 详情
     */
    @PreAuthorize("@ss.hasPermi('emg:room:query')")
    @GetMapping("/{roomNo}")
    public AjaxResult detail(@PathVariable String roomNo) {
        return success(roomService.detail(roomNo, SecurityUtils.getUserId()));
    }

    /**
     * 修改房间（API-E103）。
     *
     * @param roomNo 房间号
     * @param dto    修改入参
     * @return 成功响应
     */
    @PreAuthorize("@ss.hasPermi('emg:room:edit')")
    @Log(title = "应急房间", businessType = BusinessType.UPDATE)
    @PutMapping("/{roomNo}")
    public AjaxResult update(@PathVariable String roomNo, @Valid @RequestBody EmgRoomUpdateDto dto) {
        roomService.update(roomNo, dto, SecurityUtils.getUserId());
        return success();
    }

    /**
     * 关闭房间（API-E104）。
     *
     * @param roomNo 房间号
     * @return 成功响应
     */
    @PreAuthorize("@ss.hasPermi('emg:room:edit')")
    @Log(title = "应急房间", businessType = BusinessType.UPDATE)
    @PostMapping("/{roomNo}/close")
    public AjaxResult close(@PathVariable String roomNo) {
        roomService.close(roomNo, SecurityUtils.getUserId());
        return success();
    }

    /**
     * 加入房间（API-E105）。
     *
     * @param roomNo 房间号
     * @param dto    加入入参
     * @return 权限、实时通道地址与当前最大序号
     */
    @PreAuthorize("@ss.hasPermi('emg:room:query')")
    @Log(title = "应急房间", businessType = BusinessType.UPDATE)
    @PostMapping("/{roomNo}/join")
    public AjaxResult join(@PathVariable String roomNo, @Valid @RequestBody EmgRoomJoinDto dto) {
        Long userId = SecurityUtils.getUserId();
        return success(roomService.join(roomNo, dto, userId, SecurityUtils.getUsername(), resolveDeptId()));
    }

    /**
     * 邀请成员（API-E106）。
     *
     * @param roomNo 房间号
     * @param dto    邀请入参
     * @return 生成的邀请数量
     */
    @PreAuthorize("@ss.hasPermi('emg:room:share')")
    @Log(title = "应急房间", businessType = BusinessType.INSERT)
    @PostMapping("/{roomNo}/invite")
    public AjaxResult invite(@PathVariable String roomNo, @Valid @RequestBody EmgRoomInviteDto dto) {
        return success(roomService.invite(roomNo, dto, SecurityUtils.getUserId()));
    }

    /**
     * 我参与的房间分页（API-E107）。
     *
     * @param keyword  事件名模糊匹配
     * @param status   生效状态
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页条数，上限 200
     * @return 分页结果
     */
    @PreAuthorize("@ss.hasPermi('emg:room:list')")
    @GetMapping("/page")
    public AjaxResult page(@RequestParam(required = false) String keyword,
                           @RequestParam(required = false) String status,
                           @RequestParam(defaultValue = "1") int pageNum,
                           @RequestParam(defaultValue = "20") int pageSize) {
        return success(roomService.page(keyword, status, pageNum, pageSize, SecurityUtils.getUserId()));
    }

    /**
     * 删除房间（API-E108）。
     *
     * @param roomNo 房间号
     * @return 成功响应
     */
    @PreAuthorize("@ss.hasPermi('emg:room:remove')")
    @Log(title = "应急房间", businessType = BusinessType.DELETE)
    @DeleteMapping("/{roomNo}")
    public AjaxResult delete(@PathVariable String roomNo) {
        roomService.delete(roomNo, SecurityUtils.getUserId());
        return success();
    }

    /**
     * 补拉房间事件（详设 §6.10 末段）。
     *
     * <p>与实时流共用信封结构，单次上限 1000（服务层截断），返回 nextAfterSeq 供继续拉取。</p>
     *
     * @param roomNo   房间号
     * @param afterSeq 起始序号（不含），缺省 0
     * @param limit    单次条数，缺省 500，上限 1000
     * @return 事件列表与分页游标
     */
    @PreAuthorize("@ss.hasPermi('emg:room:query')")
    @GetMapping("/{roomNo}/events")
    public AjaxResult events(@PathVariable String roomNo,
                             @RequestParam(defaultValue = "0") long afterSeq,
                             @RequestParam(required = false) Integer limit) {
        return success(eventService.pull(roomNo, afterSeq, limit, SecurityUtils.getUserId()));
    }

    /**
     * 取当前用户部门 ID。
     *
     * <p>登录信息在未绑定部门时可能为空，这里统一兜底为 null：成员快照允许部门为空，
     * 不能因为部门缺失让建房失败。</p>
     *
     * @return 部门 ID 或 null
     */
    private Long resolveDeptId() {
        try {
            return SecurityUtils.getDeptId();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
