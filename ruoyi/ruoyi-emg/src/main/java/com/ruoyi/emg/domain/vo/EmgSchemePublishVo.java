package com.ruoyi.emg.domain.vo;

import java.time.OffsetDateTime;

/**
 * 发布结果（E705）。
 *
 * <p>idempotent 标记「本次调用是否真的改变了状态」：详设表 8-7 第 9 步要求
 * 「重复发布幂等返回」，前端据此决定是否弹「发布成功」提示。</p>
 *
 * @param schemeId    方案 ID
 * @param status      发布后状态
 * @param publisherId 发布人
 * @param publishTime 发布时间
 * @param versionNo   被标记发布的版本号
 * @param idempotent  是否为重复发布的幂等返回
 * @author 项目实施组
 */
public record EmgSchemePublishVo(Long schemeId, String status, Long publisherId,
                                 OffsetDateTime publishTime, Integer versionNo, boolean idempotent) {
}
