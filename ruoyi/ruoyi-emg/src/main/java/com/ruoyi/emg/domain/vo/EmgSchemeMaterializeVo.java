package com.ruoyi.emg.domain.vo;

/**
 * 物化结果（E711，详设表 6-15）。
 *
 * @param schemeId     方案 ID
 * @param layerId      平台图层标识
 * @param featureCount 物化要素数
 * @param status       物化状态（SUCCESS）
 * @author 项目实施组
 */
public record EmgSchemeMaterializeVo(Long schemeId, Long layerId, int featureCount, String status) {
}
