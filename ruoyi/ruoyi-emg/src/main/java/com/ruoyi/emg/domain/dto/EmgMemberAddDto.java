package com.ruoyi.emg.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 批量添加成员入参（API-E202）。
 *
 * <p>与邀请的差别：加人直接落成员记录（不需要目标用户确认），邀请了要等对方接受。
 * 两者都收 userIds/targetIds 列表，但上限同为 200，与 6018 的边界保持一致。</p>
 *
 * @param userIds 用户 ID 列表，1—200 个，必填
 * @param perm    初始席位权限：VIEW/PLOT/EDIT，必填
 *
 * @author 项目实施组
 */
public record EmgMemberAddDto(
        @NotEmpty(message = "userIds 不能为空")
        @Size(max = 200, message = "单次添加成员不得超过 200 个") List<Long> userIds,
        @NotBlank(message = "perm 不能为空") String perm) {
}
