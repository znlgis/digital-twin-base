package com.ruoyi.emg.security;

/**
 * 握手阶段解析出的登录身份。
 *
 * <p>只带房间准入需要的三个字段：用户 ID（成员判定与审计）、姓名（成员面板与广播 from）、
 * 部门（成员快照）。不直接返回平台 {@code LoginUser}：业务模块不该把平台安全模型的
 * 细节带进 WebSocket 层，也便于独立部署时换成统一身份认证的返回结构。</p>
 *
 * @param userId   用户 ID
 * @param userName 用户姓名
 * @param deptId   部门 ID，可空
 *
 * @author 项目实施组
 */
public record EmgLoginIdentity(Long userId, String userName, Long deptId) {
}
