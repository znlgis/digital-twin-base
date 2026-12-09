package com.ruoyi.gis.spatial.crs;

/**
 * 坐标系推断置信度。
 *
 * <p>依据：详细设计 §4.5 表 4-4。四级策略对应三档置信度，
 * 用户确认页面需展示置信度，低置信度必须人工确认。</p>
 *
 * @author 项目实施组
 */
public enum CrsConfidence {

    /** 高：.prj 或文件头元数据明确声明 */
    HIGH(3),
    /** 中：坐标范围推断 */
    MEDIUM(2),
    /** 低：字段命名线索 */
    LOW(1),
    /** 人工：四级全失败，只能由用户从候选列表选择 */
    MANUAL(0);

    private final int level;

    CrsConfidence(int level) {
        this.level = level;
    }

    public int getLevel() {
        return level;
    }

    /**
     * 是否达到自动采用的门槛（仅 HIGH 可直接采用）。
     *
     * <p>§4.5【坐标纪律】：禁止"猜不出来就用 4490"。中低置信度结果
     * 必须经用户确认后才进入入库步骤。</p>
     *
     * @return true 表示可直接采用
     */
    public boolean isTrusted() {
        return this == HIGH;
    }
}
