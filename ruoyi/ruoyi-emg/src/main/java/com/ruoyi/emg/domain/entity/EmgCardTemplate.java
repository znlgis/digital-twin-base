package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;

/**
 * 信息卡片模板实体（emg_card_template）。
 *  *
 *  * <p>依据：V1.0 §5.6 代码 5-4 与详设 §4.4 表 4-5。fields 用 String 承载 jsonb 数组：
 *  * 字段定义是「前端渲染契约」，业务只做数量与来源校验，不解释渲染细节；
 *  * 解析成强类型对象会让前端新增字段时被反序列化拒绝，违反 §4.6「未知字段忽略」。</p>
 *
 * @author 项目实施组
 */
public class EmgCardTemplate {

    /** 模板主键 */
    private Long cardTplId;
    /** 模板名称 */
    private String tplName;
    /** 适用事件类型，可空 */
    private String eventType;
    /** 字段定义 JSON 数组文本 */
    private String fields;
    /** 跳转地址模板 */
    private String jumpUrlTpl;
    /** 作用域 SYSTEM/PERSONAL */
    private String scope;
    /** 属主 */
    private Long ownerId;
    /** 状态 ON/OFF */
    private String status;
    /** 创建时间 */
    private OffsetDateTime createTime;
    /** 修改时间 */
    private OffsetDateTime updateTime;

    public Long getCardTplId() { return cardTplId; }
    public void setCardTplId(Long cardTplId) { this.cardTplId = cardTplId; }
    public String getTplName() { return tplName; }
    public void setTplName(String tplName) { this.tplName = tplName; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    public String getFields() { return fields; }
    public void setFields(String fields) { this.fields = fields; }
    public String getJumpUrlTpl() { return jumpUrlTpl; }
    public void setJumpUrlTpl(String jumpUrlTpl) { this.jumpUrlTpl = jumpUrlTpl; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getCreateTime() { return createTime; }
    public void setCreateTime(OffsetDateTime createTime) { this.createTime = createTime; }
    public OffsetDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(OffsetDateTime updateTime) { this.updateTime = updateTime; }
}
