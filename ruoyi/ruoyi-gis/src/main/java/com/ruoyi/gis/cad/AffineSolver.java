package com.ruoyi.gis.cad;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 仿射变换求解器。
 *
 * <p>依据：详细设计 §8.4（CAD 图纸配准流程）与代码 8-3。CAD 图纸通常只有图纸坐标
 * （毫米或米），需要通过控制点建立到地理坐标的映射。三种配准路径：</p>
 * <ul>
 *   <li>方式 A 直接指定：图纸已含工程坐标，无需变换；</li>
 *   <li>方式 B 两点配准：相似变换（平移 + 旋转 + 等比缩放），2 对点；</li>
 *   <li>方式 C 控制点配准：<b>仿射变换</b>（允许非等比缩放与斜切），3—10 对点，本类实现。</li>
 * </ul>
 *
 * <h3>模型</h3>
 * <pre>
 *   x1 = a*x + b*y + c
 *   y1 = d*x + e*y + f
 * </pre>
 * 用最小二乘求解 6 个参数（正规方程 m×m 高斯消元，m = 3 而非 6，
 * 因为 x 与 y 两个方程可<b>分别求解</b>：各自是「x/form1 = a·x + b·y + c」的线性回归）。
 *
 * <h3>为什么分别求解</h3>
 * 原设计代码 8-3 用 2n×6 的矩阵一次性求解。但 x 方向的 3 个参数只影响 x 输出的方程，
 * y 方向只影响 y 输出，两者无耦合。拆成两个 n×3 的最小二乘，矩阵规模从 6×6 降到 3×3，
 * 数值稳定性更好，也避免了 6×6 矩阵的病态问题。
 *
 * <h3>残差与阈值</h3>
 * RMSE 按图纸用途分级（§8.4）：管线/道路 ≤2 米，建筑平面 ≤5 米，示意图 ≤20 米。
 * 超阈值<b>不阻断提交</b>，只警告并记录（便于事后追溯精度）。
 *
 * @author 项目实施组
 */
@Component
public class AffineSolver {

    /** 控制点最少对数（方式 C） */
    public static final int MIN_POINTS = 3;
    /** 控制点最多对数 */
    public static final int MAX_POINTS = 10;

    /** 共线判定阈值（行列式相对值，小于此值视为奇异） */
    private static final double SINGULAR_EPSILON = 1e-10;

    /**
     * 控制点对。
     */
    public static class PointPair {
        private final double srcX;
        private final double srcY;
        private final double dstX;
        private final double dstY;

        public PointPair(double srcX, double srcY, double dstX, double dstY) {
            this.srcX = srcX;
            this.srcY = srcY;
            this.dstX = dstX;
            this.dstY = dstY;
        }

        public double getSrcX() {
            return srcX;
        }

        public double getSrcY() {
            return srcY;
        }

        public double getDstX() {
            return dstX;
        }

        public double getDstY() {
            return dstY;
        }
    }

    /**
     * 求解得到的仿射变换。
     */
    public static class AffineTransform {
        private final double a;
        private final double b;
        private final double c;
        private final double d;
        private final double e;
        private final double f;
        private final double rmse;

        public AffineTransform(double a, double b, double c, double d, double e, double f, double rmse) {
            this.a = a;
            this.b = b;
            this.c = c;
            this.d = d;
            this.e = e;
            this.f = f;
            this.rmse = rmse;
        }

        /**
         * 应用变换到单个点。
         *
         * @param x 源 X
         * @param y 源 Y
         * @return 目标坐标 [x, y]
         */
        public double[] apply(double x, double y) {
            return new double[]{a * x + b * y + c, d * x + e * y + f};
        }

        public double getA() {
            return a;
        }

        public double getB() {
            return b;
        }

        public double getC() {
            return c;
        }

        public double getD() {
            return d;
        }

        public double getE() {
            return e;
        }

        public double getF() {
            return f;
        }

        /** 残差 RMSE（米，与目标坐标同单位） */
        public double getRmse() {
            return rmse;
        }

        /**
         * 是否满足指定用途的精度阈值。
         *
         * @param thresholdMeters 阈值（米）
         * @return true 表示达标
         */
        public boolean meets(double thresholdMeters) {
            return rmse <= thresholdMeters;
        }

        @Override
        public String toString() {
            return String.format("AffineTransform[a=%.6f,b=%.6f,c=%.3f,d=%.6f,e=%.6f,f=%.3f,rmse=%.3fm]",
                    a, b, c, d, e, f, rmse);
        }
    }

    /**
     * 最小二乘求解仿射变换（方式 C）。
     *
     * @param pairs 控制点对（3—10 对）
     * @return 变换与残差
     * @throws GisBizException 1001 点数不足；2002 点共线/矩阵奇异
     */
    public AffineTransform solve(List<PointPair> pairs) {
        if (pairs == null || pairs.size() < MIN_POINTS) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID,
                    "控制点至少 " + MIN_POINTS + " 对，当前 " + (pairs == null ? 0 : pairs.size()) + " 对");
        }
        if (pairs.size() > MAX_POINTS) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID,
                    "控制点最多 " + MAX_POINTS + " 对，当前 " + pairs.size() + " 对");
        }

        int n = pairs.size();
        // 设计矩阵：每行 [x, y, 1]
        double[][] design = new double[n][3];
        double[] bx = new double[n];
        double[] by = new double[n];
        for (int i = 0; i < n; i++) {
            PointPair p = pairs.get(i);
            design[i][0] = p.getSrcX();
            design[i][1] = p.getSrcY();
            design[i][2] = 1.0;
            bx[i] = p.getDstX();
            by[i] = p.getDstY();
        }

        // 正规方程 (AᵀA)θ = Aᵀb，3×3
        double[][] normal = new double[3][3];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                double sum = 0;
                for (int k = 0; k < n; k++) {
                    sum += design[k][i] * design[k][j];
                }
                normal[i][j] = sum;
            }
        }
        double[] rhsX = new double[3];
        double[] rhsY = new double[3];
        for (int i = 0; i < 3; i++) {
            double sx = 0;
            double sy = 0;
            for (int k = 0; k < n; k++) {
                sx += design[k][i] * bx[k];
                sy += design[k][i] * by[k];
            }
            rhsX[i] = sx;
            rhsY[i] = sy;
        }

        double det = determinant3(normal);
        if (Math.abs(det) < SINGULAR_EPSILON) {
            throw new GisBizException(GisErrorCode.CRS_RECOGNIZE_FAILED,
                    "控制点共线导致矩阵奇异，请勿选择共线的控制点");
        }
        double[] px = solve3(normal, rhsX, det);
        double[] py = solve3(normal, rhsY, det);

        AffineTransform tx = new AffineTransform(px[0], px[1], px[2], py[0], py[1], py[2], 0);
        double rmse = computeRmse(pairs, tx);
        return new AffineTransform(px[0], px[1], px[2], py[0], py[1], py[2], rmse);
    }

    /**
     * 求解相似变换（方式 B，两点配准）。
     *
     * <p>模型：只有平移、旋转、等比缩放，无斜切。两点即可确定。</p>
     *
     * @param pairs 恰好 2 对控制点
     * @return 变换与残差（两点时残差恒为 0）
     */
    public AffineTransform solveSimilarity(List<PointPair> pairs) {
        if (pairs == null || pairs.size() != 2) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "两点配准需要恰好 2 对控制点");
        }
        PointPair p1 = pairs.get(0);
        PointPair p2 = pairs.get(1);
        double dxs = p2.getSrcX() - p1.getSrcX();
        double dys = p2.getSrcY() - p1.getSrcY();
        double dxd = p2.getDstX() - p1.getDstX();
        double dyd = p2.getDstY() - p1.getDstY();
        double srcLen = Math.hypot(dxs, dys);
        if (srcLen < 1e-9) {
            throw new GisBizException(GisErrorCode.PARAM_INVALID, "两个源控制点重合，无法配准");
        }
        // 复数除法得到 scale * rotation
        double scale = Math.hypot(dxd, dyd) / srcLen;
        double cos = (dxs * dxd + dys * dyd) / (srcLen * srcLen * scale);
        double sin = (dxs * dyd - dys * dxd) / (srcLen * srcLen * scale);
        double a = scale * cos;
        double b = -scale * sin;
        double d = scale * sin;
        double e = scale * cos;
        double c = p1.getDstX() - (a * p1.getSrcX() + b * p1.getSrcY());
        double f = p1.getDstY() - (d * p1.getSrcX() + e * p1.getSrcY());
        AffineTransform tx = new AffineTransform(a, b, c, d, e, f, 0);
        return new AffineTransform(a, b, c, d, e, f, computeRmse(pairs, tx));
    }

    /**
     * 计算 RMSE。
     *
     * @param pairs 控制点对
     * @param tx    变换
     * @return 均方根误差
     */
    public double computeRmse(List<PointPair> pairs, AffineTransform tx) {
        double sum = 0;
        for (PointPair p : pairs) {
            double[] mapped = tx.apply(p.getSrcX(), p.getSrcY());
            double dx = mapped[0] - p.getDstX();
            double dy = mapped[1] - p.getDstY();
            sum += dx * dx + dy * dy;
        }
        return Math.sqrt(sum / pairs.size());
    }

    /**
     * 3×3 行列式。
     *
     * @param m 矩阵
     * @return 行列式
     */
    private double determinant3(double[][] m) {
        return m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1])
                - m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0])
                + m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0]);
    }

    /**
     * 克莱姆法则解 3 元线性方程组。
     *
     * @param m   系数矩阵
     * @param rhs 右端项
     * @param det 系数矩阵行列式
     * @return 解向量
     */
    private double[] solve3(double[][] m, double[] rhs, double det) {
        double[] x = new double[3];
        for (int col = 0; col < 3; col++) {
            double[][] replaced = new double[3][3];
            for (int i = 0; i < 3; i++) {
                System.arraycopy(m[i], 0, replaced[i], 0, 3);
                replaced[i][col] = rhs[i];
            }
            x[col] = determinant3(replaced) / det;
        }
        return x;
    }
}
