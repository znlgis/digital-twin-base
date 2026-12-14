package com.ruoyi.emg.domain.entity;

import java.time.OffsetDateTime;

/**
 * 文本模板实体（emg_text_template）。
 *  *
 *  * <p>依据：V1.0 §5.6 代码 5-4 与业务方案表 6-12。bg_alpha 是 0—100 的整数百分比
 *  * （脚本头已有取舍说明），Java 侧直接是 Integer，不做 0—1 的换算。</p>
 *
 * @author 项目实施组
 */
public class EmgTextTemplate {

    /** 模板主键 */
    private Long textTplId;
    /** 模板名称 */
    private String tplName;
    /** TITLE/NOTE/LABEL/MAPNAME */
    private String textType;
    /** 字体 */
    private String fontFamily;
    /** 字号 8—72 */
    private Integer fontSize;
    /** 字体颜色 */
    private String fontColor;
    /** 边框 SOLID/DASHED/NONE */
    private String borderStyle;
    /** 背景颜色 */
    private String bgColor;
    /** 背景透明度 0—100 */
    private Integer bgAlpha;
    /** 对齐 LEFT/CENTER/RIGHT */
    private String align;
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

    public Long getTextTplId() { return textTplId; }
    public void setTextTplId(Long textTplId) { this.textTplId = textTplId; }
    public String getTplName() { return tplName; }
    public void setTplName(String tplName) { this.tplName = tplName; }
    public String getTextType() { return textType; }
    public void setTextType(String textType) { this.textType = textType; }
    public String getFontFamily() { return fontFamily; }
    public void setFontFamily(String fontFamily) { this.fontFamily = fontFamily; }
    public Integer getFontSize() { return fontSize; }
    public void setFontSize(Integer fontSize) { this.fontSize = fontSize; }
    public String getFontColor() { return fontColor; }
    public void setFontColor(String fontColor) { this.fontColor = fontColor; }
    public String getBorderStyle() { return borderStyle; }
    public void setBorderStyle(String borderStyle) { this.borderStyle = borderStyle; }
    public String getBgColor() { return bgColor; }
    public void setBgColor(String bgColor) { this.bgColor = bgColor; }
    public Integer getBgAlpha() { return bgAlpha; }
    public void setBgAlpha(Integer bgAlpha) { this.bgAlpha = bgAlpha; }
    public String getAlign() { return align; }
    public void setAlign(String align) { this.align = align; }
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
