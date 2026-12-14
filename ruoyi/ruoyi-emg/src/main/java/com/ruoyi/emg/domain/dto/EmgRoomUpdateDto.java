package com.ruoyi.emg.domain.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * 修改房间入参（API-E103）。
 *
 * <p>只开放「名称、初始视图、成员上限、有效期、模板」五个字段：房间号与房主是身份标识，
 * 状态只能走关闭/到期两条受控路径，都不允许通过普通修改接口改。
 * 这样 E103 的写语义可以被前端理解为「改展示信息」，不会误伤状态机。</p>
 *
 * @param eventName   事件名称，2—120 字，可空表示不改
 * @param templateId  模板 ID，可空表示不改
 * @param maxMembers  成员上限，2—50，可空表示不改
 * @param expireHours 延长后的有效小时数，1—24，可空表示不延期
 * @param mapView     新的初始视图，可空表示不改
 *
 * @author 项目实施组
 */
public record EmgRoomUpdateDto(
        @Size(min = 2, max = 120, message = "事件名称长度须在 2—120 字之间") String eventName,
        Long templateId,
        @Min(value = 2, message = "成员上限不得小于 2")
        @Max(value = 50, message = "成员上限不得超过 50") Integer maxMembers,
        @Min(value = 1, message = "有效期不得小于 1 小时")
        @Max(value = 24, message = "有效期不得超过 24 小时") Integer expireHours,
        Map<String, Object> mapView) {
}
