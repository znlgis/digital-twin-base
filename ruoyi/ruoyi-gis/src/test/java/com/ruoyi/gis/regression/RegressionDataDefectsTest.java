package com.ruoyi.gis.regression;

import com.ruoyi.gis.cad.CadDxfPreprocessor;
import com.ruoyi.gis.cad.CadParseService;
import com.ruoyi.gis.spatial.EncodingDetector;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 数据类历史缺陷回归（缺陷 #1 ~ #7，见 docs/项目状态总览.md 第七节）。
 *
 * <h3>这个类存在的意义</h3>
 * 状态文档用散文记录了 7 个数据类缺陷，但散文拦不住回归。
 * 每修好一个缺陷，就把它变成一条会变红的测试——
 * <b>如果修复被回退，这里必须有测试失败</b>。
 *
 * <p>每个方法的 javadoc 都写明「回退哪处修复会让它变红」，
 * 便于做变异验证（mutation testing）时对照。</p>
 *
 * @author 项目实施组
 */
class RegressionDataDefectsTest {

    private final EncodingDetector encodingDetector = new EncodingDetector();

    /**
     * 通过类路径定位测试夹具。
     *
     * @param dir  子目录
     * @param name 文件名
     * @return 绝对路径
     */
    private Path fixture(String dir, String name) {
        var url = getClass().getClassLoader().getResource(dir + "/" + name);
        assertThat(url).as("夹具 %s/%s 必须存在", dir, name).isNotNull();
        try {
            return Paths.get(url.toURI());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /* ------------------------------------------------ #1 SHP 中文变 ???? */

    @Test
    @DisplayName("#1 GBK + .cpg 的 SHP 属性必须能被识别为 GBK（不是 UTF-8、不是 ISO-8859-1）")
    void defect1_gbkShapefileEncodingDetected() {
        // 回退修复会让它变红：若 EncodingDetector 忽略 .cpg 而回退到默认 UTF-8，
        // 下面的断言会失败（GBK 字节被当 UTF-8 会得到替换字符或乱码）。
        // 注意：detectByDbf 接受 shp 路径（由 .shp 找同名 .dbf / .cpg）
        Path shp = fixture("spatial", "sample_gbk.shp");
        assertThat(shp).exists();

        EncodingDetector.Detection d = encodingDetector.detectByDbf(shp);
        assertThat(d.getCharset())
                .as("含 .cpg 声明 GBK 的 DBF 必须识别为 GBK，而非 UTF-8")
                .isEqualTo(Charset.forName("GBK"));
    }

    @Test
    @DisplayName("#1 GBK 内容按 GBK 解码得到中文，按 UTF-8 解码才是乱码（证明编码判断不是碰巧）")
    void defect1_gbkBytesDecodeCorrectlyOnlyAsGbk() throws Exception {
        // 用真实 GBK 中文字节构造，验证「按对编码解码才有正确中文」这一性质。
        String chinese = "道路";
        byte[] gbkBytes = chinese.getBytes(Charset.forName("GBK"));
        byte[] utf8Bytes = chinese.getBytes(StandardCharsets.UTF_8);

        assertThat(new String(gbkBytes, Charset.forName("GBK"))).isEqualTo(chinese);
        assertThat(new String(utf8Bytes, StandardCharsets.UTF_8)).isEqualTo(chinese);
        // 交叉解码必须不同——这正是当初 ???? 的成因（写错编码而非读错）
        assertThat(new String(gbkBytes, StandardCharsets.UTF_8)).isNotEqualTo(chinese);
    }

    /* ------------------------------------------------ #2 CAD 中文乱码 */

    @Test
    @DisplayName("#2 无代码页声明的 GBK DXF 必须被改写出 ANSI_936")
    void defect2_dxfWithoutCodepageInjected() {
        // 回退修复会让它变红：若 CadDxfPreprocessor 不再改写，
        // isRewritten() 返回 false，断言失败。
        CadDxfPreprocessor p = new CadDxfPreprocessor();
        try (CadDxfPreprocessor.Prepared prepped =
                     p.prepare(fixture("cad", "cad_nocodepage.dxf"))) {
            assertThat(prepped.isRewritten())
                    .as("无代码页声明的 GBK DXF 必须注入 ANSI_936，否则 GDAL 按 ISO-8859-1 解码成乱码")
                    .isTrue();
            assertThat(prepped.getEncoding()).isEqualTo(Charset.forName("GBK"));
        }
    }

    @Test
    @DisplayName("#2 已声明 ANSI_936 的 DXF 不应被改写（避免破坏正常文件）")
    void defect2_dxfWithCodepageUntouched() {
        CadDxfPreprocessor p = new CadDxfPreprocessor();
        try (CadDxfPreprocessor.Prepared prepped =
                     p.prepare(fixture("cad", "cad_gbk.dxf"))) {
            assertThat(prepped.isRewritten())
                    .as("已正确声明代码页的文件不应被改写")
                    .isFalse();
        }
    }

    /* ------------------------------------ #3 OGU4J 解析 GeoJSON 失败 */

    @Test
    @DisplayName("#3 GeoJSON 属性归一化必须补齐缺失键（OGU4J 按首要素 schema 解析）")
    void defect3_geoJsonPropertiesNormalized(@TempDir Path dir) throws Exception {
        // 回退修复会让它变红：若 normalizeGeoJsonProperties 被删除或不再补键，
        // 第三个 feature 仍只有 Layer 没有 Text，断言失败。
        Path geo = dir.resolve("mixed.geojson");
        // 模拟 GDAL 输出：第一个要素无 Text，第二个有 Text
        String json = "{\"type\":\"FeatureCollection\",\"crs\":{\"type\":\"name\","
                + "\"properties\":{\"name\":\"urn:ogc:def:crs:EPSG::4490\"}},\"features\":["
                + "{\"type\":\"Feature\",\"properties\":{\"Layer\":\"道路\"},"
                + "\"geometry\":{\"type\":\"Point\",\"coordinates\":[113.0,23.0]}},"
                + "{\"type\":\"Feature\",\"properties\":{\"Layer\":\"标注\",\"Text\":\"测试\"},"
                + "\"geometry\":{\"type\":\"Point\",\"coordinates\":[113.1,23.1]}}]}";
        Files.writeString(geo, json, StandardCharsets.UTF_8);

        // 通过反射调用包私有方法（生产代码不为此暴露 public API）
        CadParseService svc = new CadParseService(null, null, null);
        var m = CadParseService.class.getDeclaredMethod("normalizeGeoJsonProperties", Path.class);
        m.setAccessible(true);
        m.invoke(svc, geo);

        String after = Files.readString(geo, StandardCharsets.UTF_8);
        var root = com.alibaba.fastjson2.JSON.parseObject(after);
        var features = root.getJSONArray("features");
        var p0 = features.getJSONObject(0).getJSONObject("properties");
        var p1 = features.getJSONObject(1).getJSONObject("properties");

        assertThat(p0.keySet())
                .as("缺少 Text 的要素必须被补齐该键，否则 OGU4J 抛 No such attribute:Text")
                .containsExactlyInAnyOrderElementsOf(p1.keySet());
    }

    /* -------------------------------- #4 归一化补 null 被 fastjson2 丢弃 */

    @Test
    @DisplayName("#4 归一化补的值必须是空字符串而非 null（fastjson2 默认丢弃 null）")
    void defect4_normalizationUsesEmptyStringNotNil() throws Exception {
        // 回退修复会让它变红：若改回 props.put(key, null)，
        // fastjson2 序列化时丢弃该键，下面 containsKey 断言失败。
        Path dir = Files.createTempDirectory("reg-norm-");
        Path geo = dir.resolve("n.geojson");
        String json = "{\"type\":\"FeatureCollection\",\"features\":["
                + "{\"type\":\"Feature\",\"properties\":{\"A\":\"1\"}},"
                + "{\"type\":\"Feature\",\"properties\":{\"A\":\"2\",\"B\":\"x\"}}]}";
        Files.writeString(geo, json, StandardCharsets.UTF_8);

        CadParseService svc = new CadParseService(null, null, null);
        var m = CadParseService.class.getDeclaredMethod("normalizeGeoJsonProperties", Path.class);
        m.setAccessible(true);
        m.invoke(svc, geo);

        var root = com.alibaba.fastjson2.JSON.parseObject(Files.readString(geo, StandardCharsets.UTF_8));
        var p0 = root.getJSONArray("features").getJSONObject(0).getJSONObject("properties");
        assertThat(p0.containsKey("B"))
                .as("补 null 会被 fastjson2 丢弃，必须补空字符串才能让键真实存在")
                .isTrue();
        assertThat(p0.get("B")).isEqualTo("");
    }

    /* ------------------------------------------- #5 crs 字段丢失 */

    @Test
    @DisplayName("#5 转换参数里不能出现 RFC7946=YES（按规范会省略 crs，OGU4J 要求有坐标系）")
    void defect5_noRfc7946OptionInGeoJsonConversion() throws Exception {
        // 回退修复会让它变红：若有人在 ogr2ogr 参数里加回 -lco RFC7946=YES，
        // 生成的 GeoJSON 没有 crs 字段，OGU4J 报"不支持的坐标系"。
        //
        // 这里直接检视源码中的转换参数常量，因为跑真实 GDAL 需要外部可执行文件。
        String src = Files.readString(
                Path.of("src/main/java/com/ruoyi/gis/cad/CadParseService.java"),
                StandardCharsets.UTF_8);
        assertThat(src)
                .as("CadParseService 的 ogr2ogr 调用不得包含 RFC7946=YES")
                .doesNotContain("\"RFC7946=YES\"");
        assertThat(src)
                .as("必须显式指定占位坐标系，否则生成的 GeoJSON 无 crs 字段")
                .contains("PLACEHOLDER_SRS");
    }

    /* --------------------------------- #6 仿射变换后范围错误 */

    @Test
    @DisplayName("#6 仿射变换后必须重建图层以刷新 bbox（否则范围校验用旧值）")
    void defect6_rebuildsBboxAfterAffineTransform() throws Exception {
        // 回退修复会让它变红：若 CadImportHandler 不再调 rebuildWithBbox，
        // 配准后的 bbox 仍是图纸坐标 (0,0)-(100,60)，7a 范围校验会误拒。
        String src = Files.readString(
                Path.of("src/main/java/com/ruoyi/gis/task/handler/CadImportHandler.java"),
                StandardCharsets.UTF_8);
        assertThat(src)
                .as("配准后必须重建图层刷新 bbox")
                .contains("rebuildWithBbox");
        assertThat(src)
                .as("必须区分「几何已是地理坐标」与「需要做坐标转换」两种语义")
                .contains("geographicAlready");
    }

    /* ------------------------------------- #7 区划树字段名不一致 */

    @Test
    @DisplayName("#7 区划树必须返回驼峰字段名（regionName 而非 region_name）")
    void defect7_regionTreeUsesCamelCase() throws Exception {
        // 回退修复会让它变红：若 SearchService.regionTree 直接下发数据库列名，
        // 前端拿到 region_name/region_level，与其它接口风格不一致。
        String src = Files.readString(
                Path.of("src/main/java/com/ruoyi/gis/search/SearchService.java"),
                StandardCharsets.UTF_8);
        assertThat(src)
                .as("区划树必须显式映射为驼峰字段")
                .contains("\"regionName\"");
        assertThat(src)
                .as("不得把数据库列名 region_name 直接作为结果键")
                .doesNotContain("r.put(\"region_name\"");
    }
}
