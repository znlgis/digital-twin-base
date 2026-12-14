package com.ruoyi.gis.invariants;

import com.ruoyi.gis.cad.AffineSolver;
import com.ruoyi.gis.cad.CadDxfPreprocessor;
import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.three.IfcFloorParser;
import com.ruoyi.gis.three.TilesetValidator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("GIS CAD 配准与三维解析不变量")
class GisCadThreeInvariantsTest {

    @Test
    @DisplayName("仿射配准：控制点最多 10 对，超限拒绝")
    void affineRejectsTooManyPoints() {
        List<AffineSolver.PointPair> pairs = new ArrayList<>();
        for (int i = 0; i <= 10; i++) {
            pairs.add(new AffineSolver.PointPair(i, i * i, i * 2.0, i * i + 1.0));
        }
        assertThatThrownBy(() -> new AffineSolver().solve(pairs))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_INVALID));
    }

    @Test
    @DisplayName("相似变换：必须恰好 2 对控制点，3 对即拒绝")
    void similarityRequiresExactlyTwoPoints() {
        List<AffineSolver.PointPair> pairs = List.of(
                new AffineSolver.PointPair(0, 0, 113.0, 23.0),
                new AffineSolver.PointPair(100, 0, 113.001, 23.0),
                new AffineSolver.PointPair(0, 100, 113.0, 23.001));
        assertThatThrownBy(() -> new AffineSolver().solveSimilarity(pairs))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_INVALID));
    }

    @Test
    @DisplayName("相似变换：两个源控制点重合时拒绝（除零会得到 NaN 变换）")
    void similarityRejectsCoincidentSourcePoints() {
        List<AffineSolver.PointPair> pairs = List.of(
                new AffineSolver.PointPair(5, 5, 1, 1),
                new AffineSolver.PointPair(5, 5, 2, 2));
        assertThatThrownBy(() -> new AffineSolver().solveSimilarity(pairs))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_INVALID));
    }

    @Test
    @DisplayName("DXF 预处理：空文件必须报解析失败，不能当 UTF-8 放行")
    void dxfPreprocessorRejectsEmptyFile(@TempDir Path dir) throws Exception {
        Path empty = dir.resolve("empty.dxf");
        Files.write(empty, new byte[0]);
        assertThatThrownBy(() -> new CadDxfPreprocessor().prepare(empty))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.SPATIAL_PARSE_FAILED));
    }

    @Test
    @DisplayName("IFC 解析：楼层名支持 STEP \\X2\\...\\X0\\ 十六进制转义（中文不乱码）")
    void ifcDecodesStepUnicodeEscapes(@TempDir Path dir) throws Exception {
        String ifc = "ISO-10303-21;\nHEADER;\nFILE_SCHEMA(('IFC4'));\nENDSEC;\nDATA;\n"
                + "#21=IFCBUILDINGSTOREY('A',#2,'\\X2\\4E2D6587\\X0\\',$,$,$,.ELEMENT.,0.);\n"
                + "ENDSEC;\nEND-ISO-10303-21;\n";
        Path file = dir.resolve("unicode.ifc");
        Files.write(file, ifc.getBytes(StandardCharsets.UTF_8));

        IfcFloorParser.IfcParseResult result = new IfcFloorParser().parse(file);

        assertThat(result.getFloors()).hasSize(1);
        assertThat(result.getFloors().get(0).get("name")).isEqualTo("中文");
    }

    @Test
    @DisplayName("3D Tiles 校验：boundingVolume.sphere 必须 4 个数字")
    void tilesetValidatorChecksSphereArity(@TempDir Path dir) throws Exception {
        Path tileset = write(dir, "{\"asset\":{\"version\":\"1.0\"},\"geometricError\":500,"
                + "\"root\":{\"boundingVolume\":{\"sphere\":[0,0,0]},\"geometricError\":0}}");
        TilesetValidator.Result result = new TilesetValidator().validate(tileset);
        assertThat(result.isPassed()).isFalse();
        assertThat(result.getErrors()).anyMatch(e -> e.contains("sphere 应为 4 个数字"));
    }

    @Test
    @DisplayName("3D Tiles 校验：boundingVolume.region 必须 6 个数字")
    void tilesetValidatorChecksRegionArity(@TempDir Path dir) throws Exception {
        Path tileset = write(dir, "{\"asset\":{\"version\":\"1.0\"},\"geometricError\":500,"
                + "\"root\":{\"boundingVolume\":{\"region\":[0,0,0]},\"geometricError\":0}}");
        TilesetValidator.Result result = new TilesetValidator().validate(tileset);
        assertThat(result.isPassed()).isFalse();
        assertThat(result.getErrors()).anyMatch(e -> e.contains("region 应为 6 个数字"));
    }

    @Test
    @DisplayName("3D Tiles 校验：http(s) 远程 content 不做本地文件存在性检查")
    void tilesetValidatorAllowsRemoteContent(@TempDir Path dir) throws Exception {
        Path tileset = write(dir, "{\"asset\":{\"version\":\"1.0\"},\"geometricError\":500,"
                + "\"root\":{\"boundingVolume\":{\"box\":[0,0,0,1,0,0,0,1,0,0,0,1]},\"geometricError\":0,"
                + "\"content\":{\"uri\":\"https://cdn.example.com/tiles/tile_0.b3dm\"}}}");
        TilesetValidator.Result result = new TilesetValidator().validate(tileset);
        assertThat(result.isPassed()).as(String.join(";", result.getErrors())).isTrue();
    }

    @Test
    @DisplayName("3D Tiles 校验：region 恰好 4 个数字（不合法但不等于 6）必须报错——防阈值被改成 4")
    void tilesetValidatorRejectsFourNumberRegion(@TempDir Path dir) throws Exception {
        Path tileset = write(dir, "{\"asset\":{\"version\":\"1.0\"},\"geometricError\":500,"
                + "\"root\":{\"boundingVolume\":{\"region\":[0,0,0,0]},\"geometricError\":0}}");
        TilesetValidator.Result result = new TilesetValidator().validate(tileset);
        assertThat(result.isPassed()).isFalse();
        assertThat(result.getErrors()).anyMatch(e -> e.contains("region 应为 6 个数字"));
    }

    @Test
    @DisplayName("3D Tiles 校验：region 恰好 5 个数字同样报错（边界的另一侧）")
    void tilesetValidatorRejectsFiveNumberRegion(@TempDir Path dir) throws Exception {
        Path tileset = write(dir, "{\"asset\":{\"version\":\"1.0\"},\"geometricError\":500,"
                + "\"root\":{\"boundingVolume\":{\"region\":[0,0,0,0,0]},\"geometricError\":0}}");
        TilesetValidator.Result result = new TilesetValidator().validate(tileset);
        assertThat(result.isPassed()).isFalse();
        assertThat(result.getErrors()).anyMatch(e -> e.contains("region 应为 6 个数字"));
    }

    private Path write(Path dir, String json) throws Exception {
        Files.createDirectories(dir);
        Path file = dir.resolve("tileset.json");
        Files.write(file, json.getBytes(StandardCharsets.UTF_8));
        return file;
    }
}