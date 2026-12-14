package com.ruoyi.emg.domain.dto;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 方案检索入参（E708，详设表 6-16）。
 *
 * <p>mine=true 是「显式声明仅看本人方案」的开关：详设 §6.8 要求「禁止无条件全表扫描：
 * 至少一个条件，或显式声明仅看本人」，两者都没有时服务层返回 6001。
 * 之所以不做「条件为空就默认只查本人」的兜底：静默改变结果集会
 * 让用户以为「方案列表空了」，而真实原因是漏传条件。</p>
 *
 * @param schemeName 名称前缀，可空（非空时至少 2 字）
 * @param eventType  事件类型等值，可空
 * @param regionCode 区划码前缀，可空
 * @param statuses   状态多选，可空
 * @param beginTime  创建时间起（含），可空
 * @param endTime    创建时间止（含），可空
 * @param createdBy  创建人等值，可空
 * @param mine       仅看本人，可空
 * @param pageNum    页码，从 1 起
 * @param pageSize   每页条数，1—200
 * @author 项目实施组
 */
public record EmgSchemeQueryDto(String schemeName, String eventType, String regionCode,
                                List<String> statuses, OffsetDateTime beginTime, OffsetDateTime endTime,
                                Long createdBy, Boolean mine, Integer pageNum, Integer pageSize) {

    /**
     * 是否声明了任一检索条件（不含分页参数）。
     *
     * <p>放在 DTO 上而不是服务层内联判断：接口文档与测试都直接引用这一个方法，
     * 避免「服务层判了 5 个字段、文档写了 6 个」的不一致。</p>
     *
     * @return 有任一筛选条件返回 true
     */
    public boolean hasAnyCondition() {
        return (schemeName != null && !schemeName.isBlank())
                || (eventType != null && !eventType.isBlank())
                || (regionCode != null && !regionCode.isBlank())
                || (statuses != null && !statuses.isEmpty())
                || beginTime != null || endTime != null || createdBy != null
                || Boolean.TRUE.equals(mine);
    }
}
