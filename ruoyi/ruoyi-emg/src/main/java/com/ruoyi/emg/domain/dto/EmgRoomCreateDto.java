package com.ruoyi.emg.domain.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * 建房入参（API-E101，详设 §6.3 表 6-4）。
 *
 * <p>用 record 承载入参：校验注解直接挂在校验目标上，字段天然不可变（详设 §2.2 要求
 * domain.dto 无副作用），也不会出现「先 new 再 set 一半」的半成品对象。</p>
 *
 * <p><b>为什么 expireHours 上限是 24 而不是详设表 6-4 的 72</b>：B0 任务书把房间有效期收紧为
 * 1—24 小时（与 {@code emg.room.expire-max-hours} 默认 24 一致）。两处冲突时按任务书执行，
 * 因为有效期直接决定 Redis key 的 TTL 与到期扫描窗口，上限放大需要同步复核容量。
 * 该取舍记录在 {@code EmgRoomServiceImpl} 的注释与交付说明中。</p>
 *
 * <p><b>mapView 为什么用 Map</b>：入参是 JSON 对象，用 Map 接收后由服务层序列化进 jsonb，
 * 比要求前端再编码一层字符串更自然；「center 与 zoom 必填」的校验放在服务层，
 * 因为它依赖具体结构，用 Bean Validation 表达会写成一长串嵌套注解。</p>
 *
 * @param eventName  事件名称，2—120 字，必填
 * @param eventType  事件类型编码或中文标签，必填
 * @param password   房间口令，6—32 位且同时含字母与数字，可不填
 * @param expireHours 有效小时数，1—24，缺省取配置默认值
 * @param templateId 事件标绘模板 ID，可不填
 * @param maxMembers 成员上限，2—50，缺省 50
 * @param mapView    初始视图 JSON 对象，可不填
 *
 * @author 项目实施组
 */
public record EmgRoomCreateDto(
        @Size(min = 2, max = 120, message = "事件名称长度须在 2—120 字之间") String eventName,
        @Size(max = 32, message = "事件类型编码过长") String eventType,
        @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d)[A-Za-z0-9_@.#$%^&*!?\\-]{6,32}$",
                message = "口令须为 6—32 位且同时包含字母与数字") String password,
        @Min(value = 1, message = "有效期不得小于 1 小时")
        @Max(value = 24, message = "有效期不得超过 24 小时") Integer expireHours,
        Long templateId,
        @Min(value = 2, message = "成员上限不得小于 2")
        @Max(value = 50, message = "成员上限不得超过 50") Integer maxMembers,
        Map<String, Object> mapView) {
}
