package com.ruoyi.emg.service.impl;

import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.emg.domain.dto.EmgMemberInfo;
import com.ruoyi.system.service.ISysUserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 平台用户目录适配测试。
 *
 * <p>依据：详设 V1.0 §6.4——成员接口要返回姓名与部门快照，但业务模块必须能在
 * 没有平台用户服务的形态下（独立部署）继续工作。这里覆盖三条降级路径：
 * 服务缺失、用户不存在、查询抛异常，均要求返回 null 而不是把异常抛给调用方。</p>
 *
 * @author 项目实施组
 */
class EmgSysUserDirectoryTest {

    @SuppressWarnings("unchecked")
    private final ObjectProvider<ISysUserService> provider = mock(ObjectProvider.class);

    @Test
    @DisplayName("平台用户服务缺失时返回 null")
    void service_missing() {
        when(provider.getIfAvailable()).thenReturn(null);
        assertThat(new EmgSysUserDirectory(provider).lookup(1L)).isNull();
    }

    @Test
    @DisplayName("用户不存在时返回 null")
    void user_missing() {
        ISysUserService userService = mock(ISysUserService.class);
        when(provider.getIfAvailable()).thenReturn(userService);
        when(userService.selectUserById(1L)).thenReturn(null);
        assertThat(new EmgSysUserDirectory(provider).lookup(1L)).isNull();
    }

    @Test
    @DisplayName("查询异常被吞掉并返回 null")
    void query_failure_degrades() {
        ISysUserService userService = mock(ISysUserService.class);
        when(provider.getIfAvailable()).thenReturn(userService);
        when(userService.selectUserById(1L)).thenThrow(new IllegalStateException("db down"));
        assertThat(new EmgSysUserDirectory(provider).lookup(1L)).isNull();
    }

    @Test
    @DisplayName("昵称优先，部门名随部门对象返回")
    void resolve_nickname_and_dept() {
        ISysUserService userService = mock(ISysUserService.class);
        when(provider.getIfAvailable()).thenReturn(userService);
        SysUser user = new SysUser();
        user.setUserId(1L);
        user.setUserName("zhangsan");
        user.setNickName("张三");
        user.setDeptId(20L);
        com.ruoyi.common.core.domain.entity.SysDept dept =
                new com.ruoyi.common.core.domain.entity.SysDept();
        dept.setDeptName("应急科");
        user.setDept(dept);
        when(userService.selectUserById(1L)).thenReturn(user);

        EmgMemberInfo info = new EmgSysUserDirectory(provider).lookup(1L);
        assertThat(info).isNotNull();
        assertThat(info.userName()).isEqualTo("张三");
        assertThat(info.deptId()).isEqualTo(20L);
        assertThat(info.deptName()).isEqualTo("应急科");
    }

    @Test
    @DisplayName("昵称为空时退回登录名")
    void fallback_to_login_name() {
        ISysUserService userService = mock(ISysUserService.class);
        when(provider.getIfAvailable()).thenReturn(userService);
        SysUser user = new SysUser();
        user.setUserId(2L);
        user.setUserName("lisi");
        when(userService.selectUserById(2L)).thenReturn(user);
        assertThat(new EmgSysUserDirectory(provider).lookup(2L).userName()).isEqualTo("lisi");
    }
}
