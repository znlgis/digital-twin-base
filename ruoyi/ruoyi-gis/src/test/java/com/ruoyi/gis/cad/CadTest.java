package com.ruoyi.gis.cad;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAD 解析与配准验证（§8.4）。
 *
 * <p>覆盖三块：</p>
 * <ul>
 *   <li>DXF 编码预处理（无代码页时注入，DR-03 类场景）；</li>
 *   <li>仿射变换求解（方式 C）与相似变换（方式 B）；</li>
 *   <li>异常分支：点数不足、共线、超阈值。</li>
 * </ul>
 *
 * @author 项目实施组
 */
class CadTest {

    private final CadDxfPreprocessor preprocessor = new CadDxfPreprocessor();
    private final AffineSolver solver = new AffineSolver();

    /**
     * 通过类路径定位测试夹具。
     *
     * @param name 文件名（含扩展名）
     * @return 绝对路径
     */
    private Path fixture(String name) {
        var url = CadTest.class.getClassLoader().getResource("cad/" + name);
        assertThat(url).as("夹具 %s 必须存在", name).isNotNull();
        try {
            return Paths.get(url.toURI());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("P108-1 已声明 ANSI_936 的 GBK DXF：无需改写，直接可用")
    void gbkDxfWithCodepageUntouched() {
        try (CadDxfPreprocessor.Prepared p = preprocessor.prepare(fixture("cad_gbk.dxf"))) {
            assertThat(p.isRewritten()).as("已正确声明代码页，不应改写").isFalse();
            assertThat(p.getDeclaredCodepage()).containsIgnoringCase("936");
            assertThat(p.getEncoding().name()).isEqualTo("GBK");
        }
    }

    @Test
    @DisplayName("P108-2 无代码页声明的 GBK DXF：注入 ANSI_936 后供 GDAL 读")
    void noCodepageDxfInjected() {
        try (CadDxfPreprocessor.Prepared p = preprocessor.prepare(fixture("cad_nocodepage.dxf"))) {
            assertThat(p.isRewritten())
                    .as("无代码页声明的 GBK 内容必须注入，否则 GDAL 按 ISO-8859-1 解码乱码")
                    .isTrue();
            assertThat(p.getEncoding().name()).isEqualTo("GBK");
            assertThat(p.getPath()).isNotEqualTo(fixture("cad_nocodepage.dxf"));
        }
    }

    @Test
    @DisplayName("P108-3 UTF-8 DXF：识别为 UTF-8，不改写")
    void utf8DxfUntouched() {
        try (CadDxfPreprocessor.Prepared p = preprocessor.prepare(fixture("cad_utf8.dxf"))) {
            assertThat(p.getEncoding().name()).contains("UTF-8");
            assertThat(p.isRewritten()).isFalse();
        }
    }

    @Test
    @DisplayName("P108-4 仿射求解：纯平移变换可精确还原")
    void solveAffinePureTranslation() {
        // 源点 + (1000, 2000) = 目标点
        List<AffineSolver.PointPair> pairs = List.of(
                new AffineSolver.PointPair(0, 0, 1000, 2000),
                new AffineSolver.PointPair(100, 0, 1100, 2000),
                new AffineSolver.PointPair(0, 100, 1000, 2100),
                new AffineSolver.PointPair(100, 100, 1100, 2100));
        AffineSolver.AffineTransform tx = solver.solve(pairs);
        assertThat(tx.getA()).isCloseTo(1.0, org.assertj.core.api.Assertions.within(1e-9));
        assertThat(tx.getB()).isCloseTo(0.0, org.assertj.core.api.Assertions.within(1e-9));
        assertThat(tx.getC()).isCloseTo(1000.0, org.assertj.core.api.Assertions.within(1e-9));
        assertThat(tx.getE()).isCloseTo(1.0, org.assertj.core.api.Assertions.within(1e-9));
        assertThat(tx.getF()).isCloseTo(2000.0, org.assertj.core.api.Assertions.within(1e-9));
        assertThat(tx.getRmse()).as("无噪声平移应零残差").isLessThan(1e-6);
    }

    @Test
    @DisplayName("P108-5 仿射求解：缩放 + 平移可精确还原")
    void solveAffineScaleAndTranslate() {
        // x*0.001 + 113, y*0.001 + 23
        List<AffineSolver.PointPair> pairs = List.of(
                new AffineSolver.PointPair(0, 0, 113.0, 23.0),
                new AffineSolver.PointPair(10000, 0, 123.0, 23.0),
                new AffineSolver.PointPair(0, 10000, 113.0, 33.0));
        AffineSolver.AffineTransform tx = solver.solve(pairs);
        double[] mapped = tx.apply(5000, 5000);
        assertThat(mapped[0]).isCloseTo(118.0, org.assertj.core.api.Assertions.within(1e-6));
        assertThat(mapped[1]).isCloseTo(28.0, org.assertj.core.api.Assertions.within(1e-6));
        assertThat(tx.getRmse()).isLessThan(1e-6);
    }

    @Test
    @DisplayName("P108-6 异常分支 4a：控制点少于 3 对 → 1001")
    void solveAffineTooFewPoints() {
        List<AffineSolver.PointPair> pairs = List.of(
                new AffineSolver.PointPair(0, 0, 1, 1),
                new AffineSolver.PointPair(1, 0, 2, 1));
        assertThatThrownBy(() -> solver.solve(pairs))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_INVALID));
    }

    @Test
    @DisplayName("P108-7 异常分支 4b：控制点共线 → 2002")
    void solveAffineCollinearPoints() {
        List<AffineSolver.PointPair> pairs = List.of(
                new AffineSolver.PointPair(0, 0, 0, 0),
                new AffineSolver.PointPair(1, 1, 1, 1),
                new AffineSolver.PointPair(2, 2, 2, 2));
        assertThatThrownBy(() -> solver.solve(pairs))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.CRS_RECOGNIZE_FAILED));
    }

    @Test
    @DisplayName("P108-8 两点配准（方式 B）：相似变换保持距离比例")
    void solveSimilarity() {
        List<AffineSolver.PointPair> pairs = List.of(
                new AffineSolver.PointPair(0, 0, 113.0, 23.0),
                new AffineSolver.PointPair(100, 0, 113.001, 23.0));
        AffineSolver.AffineTransform tx = solver.solveSimilarity(pairs);
        double[] origin = tx.apply(0, 0);
        assertThat(origin[0]).isCloseTo(113.0, org.assertj.core.api.Assertions.within(1e-9));
        assertThat(origin[1]).isCloseTo(23.0, org.assertj.core.api.Assertions.within(1e-9));
        assertThat(tx.getRmse()).isLessThan(1e-9);
    }

    @Test
    @DisplayName("P108-9 RMSE 阈值分级：管线 2m / 建筑 5m / 示意 20m")
    void rmseThresholdByUsage() {
        // 构造 3 对点，其中第 3 对引入误差使 RMSE 落在大约 2—8 米之间
        List<AffineSolver.PointPair> pairs = List.of(
                new AffineSolver.PointPair(0, 0, 0, 0),
                new AffineSolver.PointPair(100, 0, 100, 0),
                new AffineSolver.PointPair(0, 100, 0, 110));
        AffineSolver.AffineTransform tx = solver.solve(pairs);
        assertThat(tx.getRmse()).isGreaterThan(0.0);
        // 阈值语义：小阈值更严格
        assertThat(tx.meets(2.0) && tx.meets(5.0) && tx.meets(20.0))
                .as("满足严格阈值必然满足宽松阈值")
                .isEqualTo(tx.meets(2.0));
    }

    @Test
    @DisplayName("P108-10 DXF 代码页注入保持组码结构（GDAL 可解析）")
    void injectedDxfIsStructurallyValid() throws Exception {
        try (CadDxfPreprocessor.Prepared p = preprocessor.prepare(fixture("cad_nocodepage.dxf"))) {
            String content = Files.readString(p.getPath(), Charset.forName("GBK"));
            assertThat(content).contains("$DWGCODEPAGE");
            assertThat(content).contains("ANSI_936");
            // 注入后仍以成对组码开头（0/SECTION）
            assertThat(content.trim()).startsWith("0");
        }
    }
}