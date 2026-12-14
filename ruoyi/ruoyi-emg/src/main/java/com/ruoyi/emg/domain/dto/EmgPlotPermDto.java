package com.ruoyi.emg.domain.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 单图形权限入参（API-E308，详设 V1.0 表 6-9）。
 *
 * <p>perms 数组每项是「目标 + 权限档」；perm 留空表示撤销该目标的授权。撤销为什么不用
 * 第三档 NONE：表 5-7 明确「不支持无权限显式拒绝」「按目标取并集」，写入 NONE 会让
 * 「授权行」与「拒绝行」并存，判定就必须引入优先级，与取并集口径冲突（详见
 * {@code EmgPlotGrantPerm} 类注释）。</p>
 *
 * <p>撤销一个不存在的授权记录返回 6116（授权记录不存在）而不是静默成功：
 * 前端在「已授权目标」列表上点删除，若记录不存在说明列表已过期，静默成功会让用户
 * 以为撤销生效而列表仍是旧数据。</p>
 *
 * @param perms 授权项，必填
 *
 * @author 项目实施组
 */
public record EmgPlotPermDto(
        @NotEmpty(message = "perms 不能为空")
        @Valid List<EmgPlotPermItem> perms) {

    /**
     * 单条授权项。
     *
     * @param targetType 授权对象类型 USER/DEPT/ROLE，必填
     * @param targetId   授权对象 ID，必填
     * @param perm       VIEW/EDIT；留空表示撤销
     *
     * @author 项目实施组
     */
    public record EmgPlotPermItem(
            @NotBlank(message = "targetType 不能为空") String targetType,
            @NotNull(message = "targetId 不能为空") Long targetId,
            String perm) {
    }
}
