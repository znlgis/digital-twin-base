package com.ruoyi.emg.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 加入房间入参（API-E105）。
 *
 * <p>clientId 必填的原因：前端断线重连时要靠它识别「同一席位的第 N 次连接」，
 * 用于游标去重与幂等；若由服务端生成，重连就变成了新席位，在线人数会虚高。</p>
 *
 * @param password 房间口令，房间设置口令时必填
 * @param clientId 前端会话标识，8—64 位，必填
 *
 * @author 项目实施组
 */
public record EmgRoomJoinDto(
        @Size(max = 32, message = "口令长度超限") String password,
        @NotBlank(message = "clientId 不能为空")
        @Size(min = 8, max = 64, message = "clientId 长度须为 8—64 位") String clientId) {
}
