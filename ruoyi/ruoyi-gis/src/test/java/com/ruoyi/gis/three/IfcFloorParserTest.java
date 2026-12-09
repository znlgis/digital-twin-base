package com.ruoyi.gis.three;

import com.ruoyi.gis.common.GisBizException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * IFC 楼层解析验证（§8.7 步骤 3—4 / 表 8-12）。
 *
 * <p>IFC 是 ISO-10303-21 文本格式，楼层信息在 IfcBuildingStorey 实体行，
 * 用行级正则即可可靠解析，无需引入 ifcopenshell。</p>
 *
 * @author 项目实施组
 */
class IfcFloorParserTest {

    private final IfcFloorParser parser = new IfcFloorParser();

    /**
     * 读测试夹具。
     *
     * @param name 文件名
     * @return 路径
     */
    private Path fixture(String name) {
        var url = IfcFloorParserTest.class.getClassLoader().getResource("three/" + name);
        assertThat(url).as("夹具 %s 必须存在", name).isNotNull();
        try {
            return Paths.get(url.toURI());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("P204-1 解析 IFC 楼层列表（3 层，按高程升序）")
    void parsesFloors() {
        IfcFloorParser.IfcParseResult r = parser.parse(fixture("test_building.ifc"));
        assertThat(r.getFloors()).hasSize(3);
        List<Map<String, Object>> floors = r.getFloors();
        assertThat(floors.get(0).get("name")).isEqualTo("一层");
        assertThat(((Number) floors.get(0).get("elevation")).doubleValue()).isEqualTo(0.0);
        assertThat(floors.get(1).get("name")).isEqualTo("二层");
        assertThat(((Number) floors.get(1).get("elevation")).doubleValue()).isEqualTo(4.2);
        assertThat(floors.get(2).get("name")).isEqualTo("三层");
        assertThat(((Number) floors.get(2).get("elevation")).doubleValue()).isEqualTo(8.4);
    }

    @Test
    @DisplayName("P204-2 楼层按高程升序排序")
    void floorsSortedByElevation(@TempDir Path dir) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("ISO-10303-21;\nHEADER;\nFILE_SCHEMA(('IFC4'));\nENDSEC;\nDATA;\n");
        sb.append("#22=IFCBUILDINGSTOREY('B',#2,'高层',$,$,$,.ELEMENT.,20.0);\n");
        sb.append("#21=IFCBUILDINGSTOREY('A',#2,'低层',$,$,$,.ELEMENT.,0.0);\n");
        sb.append("#23=IFCBUILDINGSTOREY('C',#2,'中层',$,$,$,.ELEMENT.,10.0);\n");
        sb.append("ENDSEC;\nEND-ISO-10303-21;\n");
        Path f = dir.resolve("unsorted.ifc");
        Files.write(f, sb.toString().getBytes(StandardCharsets.UTF_8));
        IfcFloorParser.IfcParseResult r = parser.parse(f);
        assertThat(r.getFloors()).extracting(m -> m.get("name"))
                .containsExactly("低层", "中层", "高层");
    }

    @Test
    @DisplayName("P204-3 分支 3b：无 IfcBuildingStorey → floors 为空但不报错")
    void noStoreyIsNotError(@TempDir Path dir) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("ISO-10303-21;\nHEADER;\nFILE_SCHEMA(('IFC4'));\nENDSEC;\nDATA;\n");
        sb.append("#1=IFCPROJECT('X',#2,'p',$,$,$,$,$,$);\n");
        sb.append("ENDSEC;\nEND-ISO-10303-21;\n");
        Path f = dir.resolve("nostorey.ifc");
        Files.write(f, sb.toString().getBytes(StandardCharsets.UTF_8));
        IfcFloorParser.IfcParseResult r = parser.parse(f);
        assertThat(r.getFloors()).isEmpty();
        assertThat(r.getEntityCount()).isGreaterThan(0);
    }

    @Test
    @DisplayName("P204-4 分支 3a：非 IFC 文件 → 2001")
    void invalidIfcFails(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("bad.ifc");
        Files.write(f, "this is not an ifc file".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> parser.parse(f))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode().getCode())
                        .isEqualTo(2001));
    }

    @Test
    @DisplayName("P204-5 提取 IFC schema 版本")
    void extractsSchema() {
        IfcFloorParser.IfcParseResult r = parser.parse(fixture("test_building.ifc"));
        assertThat(r.getSchema()).isEqualTo("IFC4");
    }

    @Test
    @DisplayName("P204-6 构件数统计与降精度标志")
    void countsEntities() {
        IfcFloorParser.IfcParseResult r = parser.parse(fixture("test_building.ifc"));
        assertThat(r.getEntityCount()).isGreaterThan(0);
        assertThat(r.isReducedPrecision()).as("夹具构件数远小于 50 万").isFalse();
    }
}
