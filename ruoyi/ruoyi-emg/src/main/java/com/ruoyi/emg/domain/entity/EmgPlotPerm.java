package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 图形级权限实体（emg.emg_plot_perm）。
 *
 * <p>依据：详设 V1.0 §5.4 与 §5.5 表 5-6。授权对象只有 USER/DEPT/ROLE 三类、权限只有
 * VIEW/EDIT 两档，因此本表刻意不做「权限位」位运算：逐条一行便于单条撤回，
 * 也能让「谁在什么时候被授权」直接通过 create_time 回答，不需要额外的授权历史表。</p>
 *
 * <p><b>ROLE 目标在本期只存不算</b>：业务侧没有读取平台角色的接口（成员快照只带 deptId），
 * 把 ROLE 当 USER 处理会造成越权，当 DEPT 处理会张冠李戴，因此按「未知即不可见」的
 * fail-closed 口径处理，见 {@code EmgPlotPermEvaluator} 的类注释。ROLE 的生效依赖 P4
 * 或平台补充角色来源。</p>
 *
 * @author 项目实施组
 */
public class EmgPlotPerm {

    /** 权限主键 */
    private Long plotPermId;
    /** 图形 ID */
    private UUID plotId;
    /** 授权对象类型，取 {@code EmgPlotGrantTarget} 名称 */
    private String targetType;
    /** 授权对象 ID：用户 ID / 部门 ID / 角色 ID */
    private Long targetId;
    /** 权限，取 {@code EmgPlotGrantPerm} 名称 */
    private String perm;
    /** 授权时间 */
    private OffsetDateTime createTime;

    public Long getPlotPermId() { return plotPermId; }
    public void setPlotPermId(Long plotPermId) { this.plotPermId = plotPermId; }
    public UUID getPlotId() { return plotId; }
    public void setPlotId(UUID plotId) { this.plotId = plotId; }
    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) { this.targetType = targetType; }
    public Long getTargetId() { return targetId; }
    public void setTargetId(Long targetId) { this.targetId = targetId; }
    public String getPerm() { return perm; }
    public void setPerm(String perm) { this.perm = perm; }
    public OffsetDateTime getCreateTime() { return createTime; }
    public void setCreateTime(OffsetDateTime createTime) { this.createTime = createTime; }
}
