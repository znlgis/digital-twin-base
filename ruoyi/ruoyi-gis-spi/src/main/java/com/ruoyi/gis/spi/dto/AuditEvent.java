package com.ruoyi.gis.spi.dto;

import java.util.Map;
import java.util.Collections;

/**
 * 审计事件（SPI-08 IAuditSpi#record）。
 *
 * <p>契约层 DTO 一律不可变：字段 final、只读 getter、无 setter。
 * 依据 V1.2 §6.15.1——入参用不可变 DTO，字段全为包装类型。</p>
 *
 * @author 项目实施组
 */
public final class AuditEvent {

    /** 操作人 ID */
    private final Long userId;
    /** 模块名，如 emg-room */
    private final String module;
    /** 动作，如 PUBLISH */
    private final String action;
    /** 对象类型 */
    private final String targetType;
    /** 对象标识 */
    private final String targetId;
    /** 详情文本，禁止写入口令与完整坐标串 */
    private final String detail;
    /** 链路 traceId */
    private final String traceId;
    /** 扩展字段 */
    private final Map<String, Object> ext;

    public AuditEvent(Long userId, String module, String action, String targetType, String targetId, String detail, String traceId, Map<String, Object> ext) {
        if (module == null || module.isEmpty()) { throw new IllegalArgumentException("module 不能为空"); }
        if (action == null || action.isEmpty()) { throw new IllegalArgumentException("action 不能为空"); }
        this.userId = userId;
        this.module = module;
        this.action = action;
        this.targetType = targetType;
        this.targetId = targetId;
        this.detail = detail;
        this.traceId = traceId;
        this.ext = ext == null ? java.util.Collections.emptyMap() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(ext));
    }

    public Long getUserId() { return userId; }
    public String getModule() { return module; }
    public String getAction() { return action; }
    public String getTargetType() { return targetType; }
    public String getTargetId() { return targetId; }
    public String getDetail() { return detail; }
    public String getTraceId() { return traceId; }
    public Map<String, Object> getExt() { return ext; }
}
