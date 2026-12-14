package com.ruoyi.emg.service;

import com.ruoyi.emg.domain.dto.EmgMemberInfo;

/**
 * 成员目录：把用户 ID 解析成姓名与部门快照。
 *
 * <p>为什么要这个抽象：本模块的 pom 只允许依赖 ruoyi-gis-spi 与 ruoyi-framework，
 * 通过 framework 传递依赖虽能编译到 {@code com.ruoyi.system}，但业务直接调用平台用户服务
 * 会让「业务可脱离平台运行」这条边界失效（独立部署时没有 sys_user 表）。
 * 抽成接口后，平台内运行时由 {@code EmgSysUserDirectory} 提供，独立部署时换成
 * 调用统一身份认证的实现，调用点不动。</p>
 *
 * <p><b>查不到时的口径</b>：返回 null，由调用方决定是报 6117（邀请目标不存在）
 * 还是降级为占位名。目录实现不抛异常，避免平台用户服务抖动把加人流程整体打断。</p>
 *
 * @author 项目实施组
 */
public interface EmgMemberDirectory {

    /**
     * 查询用户信息。
     *
     * @param userId 用户 ID
     * @return 用户信息；查不到返回 null
     */
    EmgMemberInfo lookup(Long userId);
}
