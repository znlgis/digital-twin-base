package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 标绘图形表实体（emg.emg_plot）。
 *
 * <p>依据：详设 V1.0 §4.1 表 4-1 与 §5.4 代码 5-2。表里 geom 是 PostGIS geometry(Geometry,4490)，
 * 本实体却用 {@code String} 承载 GeoJSON 文本，理由有两条：</p>
 * <ol>
 *   <li><b>不引入 GIS 实现依赖</b>：绑定 geometry 需要驱动自带的 PGobject 或 JTS 类型处理器，
 *       前者把驱动细节泄漏进业务实体，后者会把 JTS 带上业务类路径，与「业务只依赖契约层」
 *       的分层约束（BoundaryTest）冲突；</li>
 *   <li><b>转换留在 SQL 里</b>：写入用 {@code ST_GeomFromGeoJSON}、读取用 {@code ST_AsGeoJSON}，
 *       坐标系的唯一事实源就是数据库列的 SRID=4490，Java 侧没有机会悄悄改成别的坐标系。</li>
 * </ol>
 *
 * <p>style 同理用 jsonb 文本：样式是前端渲染契约，业务只存储不解释，解析成对象只会让
 * 未知字段在反序列化时被丢掉（§4.2 明确「未知字段忽略而不报错」，保留原文才做得到）。</p>
 *
 * @author 项目实施组
 */
public class EmgPlot {

    /** 图形主键，前端预生成，保证离线暂存与重连不产生重复图形 */
    private UUID plotId;
    /** 所属房间 ID，逻辑关联 emg_room.room_id */
    private Long roomId;
    /** 图形类型，取 {@code EmgPlotType} 名称 */
    private String plotType;
    /** 几何 GeoJSON 文本（读取时由 ST_AsGeoJSON 生成，写入时经 ST_GeomFromGeoJSON 落库） */
    private String geom;
    /** 图标 ID，ICON 类型使用，逻辑关联 emg_icon */
    private Long iconId;
    /** 文本模板 ID，TEXT 类型使用 */
    private Long textId;
    /** 样式 JSON 文本 */
    private String style;
    /** 层级，0—9999，越大越靠上 */
    private Integer zindex;
    /** 锁定标记：锁定后除房主与图形级 EDIT 授权者外禁止写入 */
    private Boolean locked;
    /** 默认可见标记（视图级显隐不写本列） */
    private Boolean visible;
    /** 权限作用域，取 {@code EmgPlotPermScope} 名称 */
    private String permScope;
    /** 信息卡片模板 ID，可空 */
    private Long cardTplId;
    /** 乐观锁版本号，仅图形内容变更时递增 */
    private Integer versionNo;
    /** 创建人用户 ID */
    private Long createdBy;
    /** 创建时间 */
    private OffsetDateTime createTime;
    /** 最后修改时间 */
    private OffsetDateTime updateTime;
    /** 逻辑删除标记 */
    private Boolean deleted;

    public UUID getPlotId() { return plotId; }
    public void setPlotId(UUID plotId) { this.plotId = plotId; }
    public Long getRoomId() { return roomId; }
    public void setRoomId(Long roomId) { this.roomId = roomId; }
    public String getPlotType() { return plotType; }
    public void setPlotType(String plotType) { this.plotType = plotType; }
    public String getGeom() { return geom; }
    public void setGeom(String geom) { this.geom = geom; }
    public Long getIconId() { return iconId; }
    public void setIconId(Long iconId) { this.iconId = iconId; }
    public Long getTextId() { return textId; }
    public void setTextId(Long textId) { this.textId = textId; }
    public String getStyle() { return style; }
    public void setStyle(String style) { this.style = style; }
    public Integer getZindex() { return zindex; }
    public void setZindex(Integer zindex) { this.zindex = zindex; }
    public Boolean getLocked() { return locked; }
    public void setLocked(Boolean locked) { this.locked = locked; }
    public Boolean getVisible() { return visible; }
    public void setVisible(Boolean visible) { this.visible = visible; }
    public String getPermScope() { return permScope; }
    public void setPermScope(String permScope) { this.permScope = permScope; }
    public Long getCardTplId() { return cardTplId; }
    public void setCardTplId(Long cardTplId) { this.cardTplId = cardTplId; }
    public Integer getVersionNo() { return versionNo; }
    public void setVersionNo(Integer versionNo) { this.versionNo = versionNo; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public OffsetDateTime getCreateTime() { return createTime; }
    public void setCreateTime(OffsetDateTime createTime) { this.createTime = createTime; }
    public OffsetDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(OffsetDateTime updateTime) { this.updateTime = updateTime; }
    public Boolean getDeleted() { return deleted; }
    public void setDeleted(Boolean deleted) { this.deleted = deleted; }
}
