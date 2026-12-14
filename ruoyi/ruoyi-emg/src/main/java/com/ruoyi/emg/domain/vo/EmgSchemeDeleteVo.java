package com.ruoyi.emg.domain.vo;

/**
 * 方案删除出参（E709）。
 *
 * @param schemeId 方案 ID
 * @param deleted  是否已软删
 * @author 项目实施组
 */
public record EmgSchemeDeleteVo(Long schemeId, boolean deleted) {
}
