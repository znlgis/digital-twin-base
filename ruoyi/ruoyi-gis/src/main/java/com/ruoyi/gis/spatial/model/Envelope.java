package com.ruoyi.gis.spatial.model;

/**
 * 经纬度范围（最小外接矩形）。
 *
 * <p>统一使用 WGS84 / CGCS2000 经纬度顺序（x=经度、y=纬度），
 * 不做坐标系换算；换算由适配层负责。</p>
 *
 * @author 项目实施组
 */
public class Envelope {

    /** 最小经度 */
    private double minX;
    /** 最小纬度 */
    private double minY;
    /** 最大经度 */
    private double maxX;
    /** 最大纬度 */
    private double maxY;

    public Envelope() {
    }

    public Envelope(double minX, double minY, double maxX, double maxY) {
        this.minX = minX;
        this.minY = minY;
        this.maxX = maxX;
        this.maxY = maxY;
    }

    /**
     * 合并两个范围，用于遍历要素时累积外接矩形。
     *
     * @param other 另一范围，可为 null
     * @return 合并后的新范围
     */
    public Envelope union(Envelope other) {
        if (other == null) {
            return this;
        }
        return new Envelope(
                Math.min(minX, other.minX),
                Math.min(minY, other.minY),
                Math.max(maxX, other.maxX),
                Math.max(maxY, other.maxY));
    }

    /**
     * 判断是否为空范围（坐标全为 0 且宽高为 0）。
     *
     * @return true 表示空范围
     */
    public boolean isEmpty() {
        return minX == 0 && minY == 0 && maxX == 0 && maxY == 0;
    }

    public double getMinX() {
        return minX;
    }

    public void setMinX(double minX) {
        this.minX = minX;
    }

    public double getMinY() {
        return minY;
    }

    public void setMinY(double minY) {
        this.minY = minY;
    }

    public double getMaxX() {
        return maxX;
    }

    public void setMaxX(double maxX) {
        this.maxX = maxX;
    }

    public double getMaxY() {
        return maxY;
    }

    public void setMaxY(double maxY) {
        this.maxY = maxY;
    }

    @Override
    public String toString() {
        return "Envelope[" + minX + "," + minY + " -> " + maxX + "," + maxY + ']';
    }
}
