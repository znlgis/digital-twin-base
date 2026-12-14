package com.ruoyi.emg.domain.vo;

/**
 * 动作删除结果（E404）。
 *
 * <p>把「物理删除」与「逻辑下线」两种结果放在同一个出参里：调用方必须能区分
 * 「动作已彻底不存在」与「动作还在、只是被停用」——后者仍会出现在历史绑定与
 * 已归档快照里。若两种情况都回一个空 body，前端无法决定是刷新列表还是移除行。</p>
 *
 * @param actionId 动作 ID
 * @param deleted  是否物理删除
 * @param status   删除后的状态（物理删除时为 null）
 * @author 项目实施组
 */
public record EmgActionDeleteVo(Long actionId, boolean deleted, String status) {
}
