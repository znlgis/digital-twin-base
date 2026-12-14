package com.ruoyi.emg.domain.dto;

import jakarta.validation.constraints.Size;

/**
 * 踢出成员入参（API-E205）。
 *
 * <p>reason 会写入留痕并被被踢方看到，限长 200 字：太长的文本会把广播消息撑大，
 * 且踢出理由属于运营信息，不需要长文本。</p>
 *
 * @param reason 踢出原因，可空
 *
 * @author 项目实施组
 */
public record EmgMemberKickDto(@Size(max = 200, message = "踢出原因不得超过 200 字") String reason) {
}
