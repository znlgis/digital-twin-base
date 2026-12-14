package com.ruoyi.emg.domain.vo;

/**
 * 图形授权项快照（API-E308/E309 出参与 PLOT_UPDATE 载荷共用）。
 *
 * @param targetType 授权对象类型 USER/DEPT/ROLE
 * @param targetId   授权对象 ID
 * @param perm       权限档 VIEW/EDIT
 *
 * @author 项目实施组
 */
public record EmgPlotPermEntryVo(String targetType, Long targetId, String perm) {
}
