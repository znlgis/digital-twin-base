package com.ruoyi.gis.spatial.crs;

/**
 * 坐标系候选项。
 *
 * @author 项目实施组
 */
public class CrsCandidate {

    /** EPSG 代码 */
    private final int epsg;
    /** 显示名称 */
    private final String label;
    /** 判定特征说明（展示给用户，便于人工判断） */
    private final String feature;

    public CrsCandidate(int epsg, String label, String feature) {
        this.epsg = epsg;
        this.label = label;
        this.feature = feature;
    }

    public int getEpsg() {
        return epsg;
    }

    public String getLabel() {
        return label;
    }

    public String getFeature() {
        return feature;
    }

    @Override
    public String toString() {
        return "EPSG:" + epsg + "(" + label + ")";
    }
}
