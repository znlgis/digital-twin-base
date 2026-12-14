package com.ruoyi.emg.domain.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 调整成员权限入参（API-E203）。
 *
 * @param perm 目标席位权限：VIEW/PLOT/EDIT，必填
 *
 * @author 项目实施组
 */
public record EmgMemberPermDto(@NotBlank(message = "perm 不能为空") String perm) {
}
