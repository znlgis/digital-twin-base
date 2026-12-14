package com.ruoyi.emg.domain.vo;

/**
 * 图标删除结果（E505）。
 *
 * @param iconId  图标 ID
 * @param deleted 是否已删除
 * @param status  删除后的状态（本实现只做逻辑删除，恒为 OFF 语义）
 * @author 项目实施组
 */
public record EmgIconDeleteVo(Long iconId, boolean deleted, String status) {
}
