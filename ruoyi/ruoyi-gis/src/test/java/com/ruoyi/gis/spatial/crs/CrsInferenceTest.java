package com.ruoyi.gis.spatial.crs;

import com.ruoyi.gis.spatial.EncodingDetector;
import com.ruoyi.gis.spatial.ShpEncodingStager;
import com.ruoyi.gis.spatial.impl.OguLayerConverter;
import com.ruoyi.gis.spatial.impl.OguSpatialIoServiceImpl;
import com.ruoyi.gis.spatial.impl.TransformService;
import com.ruoyi.gis.spatial.model.ReadRequest;
import com.ruoyi.gis.spatial.model.SpatialLayer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 坐标系推断验证（§4.5 四级策略）。
 *
 * <p>核心风险：坐标系判断错误会导致数据整体偏移数百米甚至数公里，肉眼不易发现，
 * 且入库后修改需重建表并重投影全部要素（不可逆污染）。</p>
 *
 * <p>【坐标纪律】本测试重点验证：<b>禁止"猜不出来就用 4490"</b>——
 * 四级全失败时必须返回候选列表且 {@code isConfirmed()} 为 false。</p>
 *
 * @author 项目实施组
 */
class CrsInferenceTest {

    private static final String DIR = "src/test/resources/spatial/";
    private static CrsInferenceService service;
    private static OguSpatialIoServiceImpl reader;

    @BeforeAll
    static void setUp() {
        PrjStrategy prj = new PrjStrategy();
        CoordinateRangeStrategy range = new CoordinateRangeStrategy();
        FieldNamingStrategy naming = new FieldNamingStrategy();
        service = new CrsInferenceService(List.of(naming, range, prj), range);
        reader = new OguSpatialIoServiceImpl(new OguLayerConverter(), new TransformService(),
                new EncodingDetector(), new ShpEncodingStager());
    }

    /**
     * 通过类路径定位测试夹具的绝对路径。
     *
     * <p>用类路径而非 {@code src/test/resources} 相对路径：surefire 的工作目录
     * 受 Maven 调用方式影响（从根目录带 -pl 调用时 cwd 不是模块目录），
     * 相对路径会失效。</p>
     *
     * @param name 夹具名（不含扩展名）
     * @param ext  扩展名（含点）
     * @return 绝对路径
     */
    private Path fixture(String name, String ext) {
        var url = CrsInferenceTest.class.getClassLoader().getResource("spatial/" + name + ext);
        if (url == null) {
            throw new IllegalStateException("测试夹具缺失：" + name + ext);
        }
        try {
            return Paths.get(url.toURI());
        } catch (Exception e) {
            throw new IllegalStateException("夹具路径解析失败：" + e.getMessage(), e);
        }
    }

    private SpatialLayer read(String name) throws Exception {
        return reader.read(ReadRequest.ofFile(fixture(name, ".shp").toString()));
    }

    private String prjOf(String name) throws Exception {
        Path p = fixture(name, ".prj");
        return Files.exists(p) ? Files.readString(p) : null;
    }

    @Test
    @DisplayName("P102-10 一级策略：.prj 声明 4490 → HIGH 且可自动采用")
    void prjDeclares4490() throws Exception {
        CrsInferenceResult r = service.infer(read("sample_poi"), prjOf("sample_poi"));
        assertThat(r.isConfirmed()).isTrue();
        assertThat(r.getStrategy()).isEqualTo("PRJ");
        assertThat(r.getConfidence()).isEqualTo(CrsConfidence.HIGH);
        assertThat(r.getEpsg()).isEqualTo(4490);
        assertThat(r.isAutoApplicable()).as("HIGH 置信度可直接采用").isTrue();
    }

    @Test
    @DisplayName("P102-11 一级策略：.prj 声明 3857 → HIGH")
    void prjDeclares3857() throws Exception {
        CrsInferenceResult r = service.infer(read("sample_3857"), prjOf("sample_3857"));
        assertThat(r.isConfirmed()).isTrue();
        assertThat(r.getEpsg()).isEqualTo(3857);
        assertThat(r.getConfidence()).isEqualTo(CrsConfidence.HIGH);
    }

    @Test
    @DisplayName("P102-12 一级策略：.prj 声明高斯 39 带 → EPSG:4527")
    void prjDeclaresGauss() throws Exception {
        CrsInferenceResult r = service.infer(read("sample_gauss39"), prjOf("sample_gauss39"));
        assertThat(r.isConfirmed()).isTrue();
        assertThat(r.getEpsg()).as("39 带应为 EPSG:4527").isEqualTo(4527);
    }

    @Test
    @DisplayName("P102-13 三级策略：无 .prj 但坐标在国境内 → MEDIUM(4490)，不可自动采用")
    void noPrjRangeInference() throws Exception {
        SpatialLayer layer = read("sample_noprj");
        CrsInferenceResult r = service.infer(layer, null);
        assertThat(r.isConfirmed()).isTrue();
        assertThat(r.getStrategy()).isEqualTo("COORD_RANGE");
        assertThat(r.getEpsg()).isEqualTo(4490);
        assertThat(r.getConfidence()).isEqualTo(CrsConfidence.MEDIUM);
        assertThat(r.isAutoApplicable())
                .as("中置信度必须用户确认，不得自动采用（坐标纪律）").isFalse();
    }

    @Test
    @DisplayName("P102-14 交叉校验：.prj 声明 4326 但坐标为百万级 → 降级为待确认")
    void crossCheckDetectsMislabeledPrj() throws Exception {
        SpatialLayer layer = read("sample_3857");
        // 伪造一份声明 WGS84 地理坐标的 prj（模拟"数据被错误定义过坐标系"）
        String wrongPrj = "GEOGCS[\"WGS 84\",DATUM[\"WGS_1984\",SPHEROID[\"WGS 84\",6378137,298.257223563]],PRIMEM[\"Greenwich\",0],UNIT[\"degree\",0.0174532925199433],AUTHORITY[\"EPSG\",\"4326\"]]";
        CrsInferenceResult r = service.infer(layer, wrongPrj);
        assertThat(r.isConfirmed())
                .as("声明与实际坐标矛盾时必须降级，不得按声明入库").isFalse();
        assertThat(r.isManualConfirm()).isTrue();
        assertThat(r.getCandidates()).isNotEmpty();
    }

    @Test
    @DisplayName("P102-15 兜底：无 prj、坐标不可识别、命名无线索 → 待确认并给出候选")
    void fallbackReturnsCandidates() throws Exception {
        SpatialLayer layer = read("sample_3857");
        // 四级策略全部失效的条件：
        //   .prj 不传（一级/二级失效）
        //   bbox 改为不可识别区间（三级失效）
        //   图层名去掉 3857/web/mercator 线索（四级失效）
        layer.setBbox(new com.ruoyi.gis.spatial.model.Envelope(1, 1, 2, 2));
        layer.setLayerName("anonymous_layer");
        CrsInferenceResult r = service.infer(layer, null);
        assertThat(r.isConfirmed())
                .as("四级全失败时必须待确认，禁止静默回退 4490（§4.5 坐标纪律）").isFalse();
        assertThat(r.isManualConfirm()).isTrue();
        assertThat(r.getCandidates()).isNotEmpty();
        assertThat(r.getCandidates()).extracting(CrsCandidate::getEpsg)
                .as("候选应包含 3857 供用户选择").contains(3857);
    }

    @Test
    @DisplayName("P102-18 四级命名线索优先于兜底：图层名含 3857 时不进入待确认，但不可自动采用")
    void namingClueBeatsFallback() throws Exception {
        SpatialLayer layer = read("sample_3857");
        layer.setBbox(new com.ruoyi.gis.spatial.model.Envelope(1, 1, 2, 2));
        // 图层名保留 3857 线索 → 四级策略应命中
        CrsInferenceResult r = service.infer(layer, null);
        assertThat(r.isConfirmed()).isTrue();
        assertThat(r.getStrategy()).isEqualTo("FIELD_NAMING");
        assertThat(r.getConfidence()).isEqualTo(CrsConfidence.LOW);
        assertThat(r.isAutoApplicable()).as("低置信度必须人工确认").isFalse();
    }

    @Test
    @DisplayName("P102-16 高斯带号与 EPSG 映射正确（25 带=4513，39 带=4527）")
    void gaussBandMapping() {
        assertThat(CoordinateRangeStrategy.epsgOfBand(25)).isEqualTo(4513);
        assertThat(CoordinateRangeStrategy.epsgOfBand(39)).isEqualTo(4527);
        assertThat(CoordinateRangeStrategy.epsgOfBand(45)).isEqualTo(4533);
        assertThat(CoordinateRangeStrategy.bandOf(4513)).isEqualTo(25);
        assertThat(CoordinateRangeStrategy.bandOf(4527)).isEqualTo(39);
        assertThat(CoordinateRangeStrategy.epsgOfBand(99)).isNull();
    }

    @Test
    @DisplayName("P102-17 四级策略：图层名含 3857 线索 → LOW，不可自动采用")
    void namingHintIsLowConfidence() throws Exception {
        SpatialLayer layer = read("sample_3857");
        layer.setLayerName("project_layers_3857");
        layer.setBbox(null);
        CrsInferenceResult r = service.infer(layer, null);
        assertThat(r.isConfirmed()).isTrue();
        assertThat(r.getStrategy()).isEqualTo("FIELD_NAMING");
        assertThat(r.getConfidence()).isEqualTo(CrsConfidence.LOW);
        assertThat(r.isAutoApplicable()).isFalse();
    }
}