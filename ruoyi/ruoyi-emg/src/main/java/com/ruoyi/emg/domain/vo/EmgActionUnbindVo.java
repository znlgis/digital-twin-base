package com.ruoyi.emg.domain.vo;

import java.util.UUID;

/**
 * 动作解绑出参（E406）。
 *
 * @param bindId 被解绑的绑定 ID
 * @param plotId 图形 UUID
 * @param seq    留痕/广播序号
 * @author 项目实施组
 */
public record EmgActionUnbindVo(Long bindId, UUID plotId, long seq) {
}
