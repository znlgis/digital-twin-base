package com.ruoyi.emg.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 邀请成员入参（API-E106）。
 *
 * <p>批量上限取 200 而不是通用批量上限 500（§6.11 表 6-20 与 §14.1 的 6018「批量超 200」）：
 * 邀请会逐条落库并触发站内通知，500 条一次会在事务里产生 500 次插入 +
 * 500 次通知，响应时间不可控；200 是错误码表已经写死的边界，直接对齐避免两套阈值。</p>
 *
 * @param targetType 邀请对象类型：USER/DEPT/ROLE，必填
 * @param targetIds  邀请对象 ID 列表，1—200 个，必填
 *
 * @author 项目实施组
 */
public record EmgRoomInviteDto(
        @NotBlank(message = "targetType 不能为空") String targetType,
        @NotEmpty(message = "targetIds 不能为空")
        @Size(max = 200, message = "单次邀请对象不得超过 200 个") List<Long> targetIds) {
}
