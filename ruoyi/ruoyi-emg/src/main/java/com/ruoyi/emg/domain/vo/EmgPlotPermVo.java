package com.ruoyi.emg.domain.vo;

import java.util.List;
import java.util.UUID;

/**
 * 单图形权限结果（API-E308 出参）。
 *
 * <p>返回该图形变更后的完整授权列表，而不是只回显本次提交的项：撤销是删除记录，
 * 只回显提交项会让前端无法发现「被删除的那条已不在列表里」。</p>
 *
 * @param plotId 图形 UUID
 * @param perms  变更后的完整授权列表
 * @param seq    授权变更事件序号
 *
 * @author 项目实施组
 */
public record EmgPlotPermVo(UUID plotId, List<EmgPlotPermEntryVo> perms, long seq) {
}
