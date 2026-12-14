package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 图形与动作绑定实体（emg_plot_action）。
 *  *
 *  * <p>依据：V1.0 §5.4 代码 5-3 与业务方案表 6-7。表本身在 E1_2（P3 建），本批补实体与
 *  * Mapper：动作绑定属库域（E405/E406），但绑定关系挂在标绘域的表上，这是 §5.9 的划分。</p>
 *  *
 *  * <p>status 用逻辑下线而不是物理删除：动作随版本快照归档、随方案还原（业务方案 §5.9），
 *  * 物理删除会让已归档快照里的 bind_id 失去反查依据。</p>
 *
 * @author 项目实施组
 */
public class EmgPlotAction {

    /** 绑定主键 */
    private Long bindId;
    /** 图形 ID */
    private UUID plotId;
    /** 动作库 ID */
    private Long actionId;
    /** 动作参数 JSON 文本 */
    private String params;
    /** 单次播放时长毫秒 */
    private Integer durationMs;
    /** 循环次数，0 为无限 */
    private Integer loopCount;
    /** 绑定状态 ON/OFF */
    private String status;
    /** 绑定时间 */
    private OffsetDateTime createTime;
    /** 动作类型（连表投影，用于类型去重） */
    private String actionType;
    /** 动作名称（连表投影，用于出参展示） */
    private String actionName;

    public Long getBindId() { return bindId; }
    public void setBindId(Long bindId) { this.bindId = bindId; }
    public UUID getPlotId() { return plotId; }
    public void setPlotId(UUID plotId) { this.plotId = plotId; }
    public Long getActionId() { return actionId; }
    public void setActionId(Long actionId) { this.actionId = actionId; }
    public String getParams() { return params; }
    public void setParams(String params) { this.params = params; }
    public Integer getDurationMs() { return durationMs; }
    public void setDurationMs(Integer durationMs) { this.durationMs = durationMs; }
    public Integer getLoopCount() { return loopCount; }
    public void setLoopCount(Integer loopCount) { this.loopCount = loopCount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getCreateTime() { return createTime; }
    public void setCreateTime(OffsetDateTime createTime) { this.createTime = createTime; }
    public String getActionType() { return actionType; }
    public void setActionType(String actionType) { this.actionType = actionType; }
    public String getActionName() { return actionName; }
    public void setActionName(String actionName) { this.actionName = actionName; }
}
