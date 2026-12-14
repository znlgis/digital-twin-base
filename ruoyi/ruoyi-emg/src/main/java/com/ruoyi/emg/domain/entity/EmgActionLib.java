package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;

/**
 * 动作库实体（emg_action_lib）。
 *  *
 *  * <p>依据：V1.0 §5.6 代码 5-4 与业务方案表 6-8。params_default 用 String 承载 jsonb
 *  * 文本：动作参数的结构随类型不同（见 {@code EmgActionType}），业务侧只做「原样存取 +
 *  * 按键校验」，解析成 Map 只会在序列化时丢掉未知键，反而破坏前后兼容（§4.6）。</p>
 *
 * @author 项目实施组
 */
public class EmgActionLib {

    /** 动作主键 */
    private Long actionId;
    /** 动作名称 */
    private String actionName;
    /** 动作类型 BLINK/SCALE/ROTATE/PATH */
    private String actionType;
    /** 默认参数 JSON 文本 */
    private String paramsDefault;
    /** 动作分类 */
    private String category;
    /** 是否内置 */
    private Boolean builtin;
    /** 自定义动作属主 */
    private Long ownerId;
    /** 状态 ON/OFF */
    private String status;
    /** 创建时间 */
    private OffsetDateTime createTime;
    /** 修改时间 */
    private OffsetDateTime updateTime;

    public Long getActionId() { return actionId; }
    public void setActionId(Long actionId) { this.actionId = actionId; }
    public String getActionName() { return actionName; }
    public void setActionName(String actionName) { this.actionName = actionName; }
    public String getActionType() { return actionType; }
    public void setActionType(String actionType) { this.actionType = actionType; }
    public String getParamsDefault() { return paramsDefault; }
    public void setParamsDefault(String paramsDefault) { this.paramsDefault = paramsDefault; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public Boolean getBuiltin() { return builtin; }
    public void setBuiltin(Boolean builtin) { this.builtin = builtin; }
    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getCreateTime() { return createTime; }
    public void setCreateTime(OffsetDateTime createTime) { this.createTime = createTime; }
    public OffsetDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(OffsetDateTime updateTime) { this.updateTime = updateTime; }
}
