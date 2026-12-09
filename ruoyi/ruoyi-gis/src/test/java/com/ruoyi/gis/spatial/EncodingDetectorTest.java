package com.ruoyi.gis.spatial;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P102 编码检测验证（DR-03）。
 *
 * <p>依据：详细设计 §4.4（字符集检测与中文处理）。</p>
 *
 * <h3>验证的核心风险</h3>
 * OGU4J 的 {@code ShpUtil.check()} 只认 {@code .cpg} 与 LDID=0x4D，其它情况回退 UTF-8。
 * 国内 SHP 大量由 ArcGIS/国产软件写出，LDID 常被误标为 0x03 或留 0x00，实际内容是 GBK——
 * 直接读取必然乱码。本测试用<b>真实生成的 GBK/UTF-8 SHP 数据集</b>覆盖这些场景。
 *
 * <h3>测试夹具</h3>
 * <table border="1">
 *   <tr><th>夹具</th><th>内容编码</th><th>LDID</th><th>.cpg</th><th>期望判定</th></tr>
 *   <tr><td>sample_poi</td><td>UTF-8</td><td>0x00</td><td>UTF-8</td><td>UTF-8（cpg 优先）</td></tr>
 *   <tr><td>sample_gbk</td><td>GBK</td><td>0x00</td><td>GBK</td><td>GBK（cpg 优先）</td></tr>
 *   <tr><td>sample_gbk_ldid03</td><td>GBK</td><td>0x03</td><td>无</td><td><b>GBK（启发式，DR-03 主场景）</b></td></tr>
 *   <tr><td>sample_gbk_ldid00</td><td>GBK</td><td>0x00</td><td>无</td><td><b>GBK（启发式，DR-03 主场景）</b></td></tr>
 *   <tr><td>sample_utf8_ldid00</td><td>UTF-8</td><td>0x00</td><td>无</td><td>UTF-8（启发式不误判）</td></tr>
 * </table>
 *
 * @author 项目实施组
 */
class EncodingDetectorTest {

    private static final String DIR = "src/test/resources/spatial/";

    private final EncodingDetector detector = new EncodingDetector();

    private Path shp(String name) {
        return Paths.get(DIR + name + ".shp");
    }

    @Test
    @DisplayName("P102-1 .cpg 显式声明 UTF-8 时直接采用")
    void cpgDeclaredUtf8() {
        EncodingDetector.Detection d = detector.detectByDbf(shp("sample_poi"));
        assertThat(d.getCharset()).isEqualTo(StandardCharsets.UTF_8);
        assertThat(d.getSource()).isEqualTo("CPG");
        assertThat(d.isWarned()).isFalse();
    }

    @Test
    @DisplayName("P102-2 .cpg 显式声明 GBK 时直接采用")
    void cpgDeclaredGbk() {
        EncodingDetector.Detection d = detector.detectByDbf(shp("sample_gbk"));
        assertThat(d.getCharset().name()).isEqualTo("GBK");
        assertThat(d.getSource()).isEqualTo("CPG");
    }

    @Test
    @DisplayName("P102-3 DR-03 主场景：LDID=0x03 声明 Windows-1252 实为 GBK，启发式判为 GBK 并告警")
    void mislabeledLdid03Gbk() {
        EncodingDetector.Detection d = detector.detectByDbf(shp("sample_gbk_ldid03"));
        assertThat(d.getCharset().name())
                .as("LDID=0x03 且内容为 GBK，必须判为 GBK（OGU4J 会误判 UTF-8）")
                .isEqualTo("GBK");
        assertThat(d.getSource()).isEqualTo("HEURISTIC");
        assertThat(d.isWarned()).isTrue();
        assertThat(d.getMessage()).contains("0x03");
    }

    @Test
    @DisplayName("P102-4 DR-03 主场景：LDID=0x00 未声明且内容为 GBK，启发式判为 GBK")
    void undeclaredLdid00Gbk() {
        EncodingDetector.Detection d = detector.detectByDbf(shp("sample_gbk_ldid00"));
        assertThat(d.getCharset().name()).isEqualTo("GBK");
        assertThat(d.getSource()).isEqualTo("HEURISTIC");
        assertThat(d.isWarned()).isTrue();
    }

    @Test
    @DisplayName("P102-5 LDID=0x00 且内容为 UTF-8，启发式不误判为 GBK")
    void undeclaredLdid00Utf8() {
        EncodingDetector.Detection d = detector.detectByDbf(shp("sample_utf8_ldid00"));
        assertThat(d.getCharset())
                .as("UTF-8 中文三字节序列是强证据，不应被 GBK 双字节统计压过")
                .isEqualTo(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("P102-6 纯 ASCII 数据回退 UTF-8（两编码等价，UTF-8 更安全）")
    void asciiOnlyFallsBackToUtf8() {
        byte[] ascii = "name,category,population".getBytes(StandardCharsets.US_ASCII);
        assertThat(detector.heuristic(ascii)).isEqualTo(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("P102-7 启发式：UTF-8 中文样本判为 UTF-8，GBK 中文样本判为 GBK")
    void heuristicDistinguishesRealSamples() {
        // 佛山祖庙
        byte[] utf8 = "佛山祖庙千灯湖公园南海神庙".getBytes(StandardCharsets.UTF_8);
        byte[] gbk = "佛山祖庙千灯湖公园南海神庙".getBytes(Charset.forName("GBK"));
        assertThat(detector.heuristic(utf8)).isEqualTo(StandardCharsets.UTF_8);
        assertThat(detector.heuristic(gbk).name()).isEqualTo("GBK");
    }

    @Test
    @DisplayName("P102-8 注入器：OGU4J 会误判时生成临时 .cpg，读完清理")
    void stagerInjectsCpgWhenNeeded() throws Exception {
        ShpEncodingStager stager = new ShpEncodingStager();
        EncodingDetector.Detection d = detector.detectByDbf(shp("sample_gbk_ldid03"));
        try (ShpEncodingStager.Staged staged = stager.stage(shp("sample_gbk_ldid03"), d)) {
            assertThat(staged.isStaged())
                    .as("LDID=0x03 的 GBK 数据，OGU4J 会选 UTF-8，必须注入")
                    .isTrue();
            Path stagedShp = staged.getShpPath();
            assertThat(stagedShp).exists();
            Path cpg = Path.of(stagedShp.toString().replace(".shp", ".cpg"));
            assertThat(cpg).exists();
            assertThat(java.nio.file.Files.readString(cpg).trim()).isEqualTo("GBK");
        }
    }

    @Test
    @DisplayName("P102-9 注入器：OGU4J 判断一致时不生成临时目录（零开销）")
    void stagerSkipsWhenOgu4jAgrees() throws Exception {
        ShpEncodingStager stager = new ShpEncodingStager();
        // sample_gbk 有 .cpg=GBK，检测也是 GBK → 无需注入
        EncodingDetector.Detection d = detector.detectByDbf(shp("sample_gbk"));
        try (ShpEncodingStager.Staged staged = stager.stage(shp("sample_gbk"), d)) {
            assertThat(staged.isStaged()).isFalse();
            assertThat(staged.getShpPath()).isEqualTo(shp("sample_gbk"));
        }
    }
}
