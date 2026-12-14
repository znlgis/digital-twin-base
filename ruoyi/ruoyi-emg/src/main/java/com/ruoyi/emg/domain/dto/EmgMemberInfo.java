package com.ruoyi.emg.domain.dto;

/**
 * 成员目录查询结果（用户姓名与部门快照）。
 *
 * <p>为什么单独定义而不是直接返回 {@code SysUser}：业务模块不应当把平台用户实体
 * 带进自己的服务签名里——一旦平台升级改了 SysUser 字段，业务适配层全部要改；
 * 这里只保留落库需要的三个字段，边界清晰。</p>
 *
 * @param userId   用户 ID
 * @param userName 用户姓名
 * @param deptId   部门 ID，可空
 * @param deptName 部门名称，可空
 *
 * @author 项目实施组
 */
public record EmgMemberInfo(Long userId, String userName, Long deptId, String deptName) {
}
