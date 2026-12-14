package com.ruoyi.gis.spi.dto;

import java.util.List;
import java.util.Collections;

/**
 * 要素批量保存结果（SPI-02 出参）。
 *
 * <p>部分成功语义：逐条返回结果，不整批回滚。</p>
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class FeatureSaveResult {

    /** 成功条数 */
    private final Integer savedCount;
    /** 失败条数 */
    private final Integer failedCount;
    /** 失败要素 UUID 清单 */
    private final List<String> failedFeatureUuids;
    /** 失败原因清单 */
    private final List<String> messages;

    public FeatureSaveResult(Integer savedCount, Integer failedCount, List<String> failedFeatureUuids, List<String> messages) {
        if (savedCount == null) { throw new IllegalArgumentException("savedCount 不能为空"); }
        if (failedCount == null) { throw new IllegalArgumentException("failedCount 不能为空"); }
        this.savedCount = savedCount;
        this.failedCount = failedCount;
        this.failedFeatureUuids = failedFeatureUuids == null ? java.util.Collections.emptyList() : java.util.List.copyOf(failedFeatureUuids);
        this.messages = messages == null ? java.util.Collections.emptyList() : java.util.List.copyOf(messages);
    }

    public Integer getSavedCount() { return savedCount; }
    public Integer getFailedCount() { return failedCount; }
    public List<String> getFailedFeatureUuids() { return failedFeatureUuids; }
    public List<String> getMessages() { return messages; }
}
