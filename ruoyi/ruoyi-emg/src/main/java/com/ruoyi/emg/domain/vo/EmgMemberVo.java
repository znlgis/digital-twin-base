package com.ruoyi.emg.domain.vo;

import java.time.OffsetDateTime;

/**
 * 成员行（API-E201）。
 *
 * <p>online 由服务层用在线集合（Redis/本地注册表）与库内冷备合并后的结果，
 * 以在线集合为准（详设 §6.4：接口返回时与数据库状态做一次合并，避免断连残留）。</p>
 *
 * @param memberId       成员主键
 * @param userId         用户 ID
 * @param userName       姓名
 * @param deptId         部门 ID，可空
 * @param deptName       部门名称，可空
 * @param perm           权限档
 * @param permLabel      权限中文名
 * @param online         是否在线
 * @param lastActiveTime 最后活跃时间，可空
 * @param status         成员状态
 *
 * @author 项目实施组
 */
public record EmgMemberVo(Long memberId, Long userId, String userName, Long deptId, String deptName,
                          String perm, String permLabel, boolean online, OffsetDateTime lastActiveTime,
                          String status) {
}
