package com.ruoyi.emg.service.impl;

import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.emg.collab.EmgDataSourceContext;
import com.ruoyi.emg.domain.dto.EmgMemberInfo;
import com.ruoyi.emg.service.EmgMemberDirectory;
import com.ruoyi.system.service.ISysUserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 基于平台用户服务的成员目录实现。
 *
 * <p>依据：详设 V1.0 §6.4——成员接口要返回 userName 与 deptName，落成员表时按快照存。
 * 平台内运行时直接读 {@code sys_user}（经 framework 传递依赖可见），
 * 不新增业务—平台模块依赖。</p>
 *
 * <h3>为什么用 ObjectProvider 而不是直接注入</h3>
 * 业务独立部署时容器里没有 {@link ISysUserService}；直接注入会导致启动失败。
 * 用 ObjectProvider 后，缺失时返回 null，调用方降级为占位名（见 {@code EmgMemberServiceImpl}），
 * 加人流程仍可完成，等平台接通后再由同步任务补齐姓名。</p>
 *
 * @author 项目实施组
 */
@Component
public class EmgSysUserDirectory implements EmgMemberDirectory {

    private static final Logger log = LoggerFactory.getLogger(EmgSysUserDirectory.class);

    private final ObjectProvider<ISysUserService> userServiceProvider;

    /**
     * 构造目录实现。
     *
     * @param userServiceProvider 平台用户服务，可缺失
     */
    public EmgSysUserDirectory(ObjectProvider<ISysUserService> userServiceProvider) {
        this.userServiceProvider = userServiceProvider;
    }

    /**
     * 查询用户信息。
     *
     * @param userId 用户 ID
     * @return 用户信息；平台服务缺失、用户不存在或查询异常时返回 null
     */
    @Override
    public EmgMemberInfo lookup(Long userId) {
        if (userId == null) {
            return null;
        }
        ISysUserService userService = userServiceProvider.getIfAvailable();
        if (userService == null) {
            return null;
        }
        try {
            // 平台用户表在 master（MySQL）：调用方可能已在 slave 上下文里，必须显式切回
            SysUser user = EmgDataSourceContext.runOnMaster(() -> userService.selectUserById(userId));
            if (user == null) {
                return null;
            }
            String userName = user.getNickName() == null || user.getNickName().isBlank()
                    ? user.getUserName() : user.getNickName();
            String deptName = user.getDept() == null ? null : user.getDept().getDeptName();
            return new EmgMemberInfo(userId, userName, user.getDeptId(), deptName);
        } catch (RuntimeException e) {
            log.warn("查询平台用户信息失败：userId={}, cause={}", userId, e.getMessage());
            return null;
        }
    }
}
