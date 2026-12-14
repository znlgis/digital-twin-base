package com.ruoyi.emg.domain.dto;

/**
 * 方案版本恢复入参（E704）。
 *
 * <p>恢复 = 以旧版本快照为内容、生成一个<b>新版本</b>，而不是把旧版本改回当前版：
 * 业务方案 §5.6 明确「版本不可变，任何变更须生成新版本」（ACB-09 也以此判定）。</p>
 *
 * @param changeNote 变更说明，可空（服务层会补「恢复自版本 N」）
 * @author 项目实施组
 */
public record EmgSchemeRestoreDto(String changeNote) {
}
