package com.ruoyi.gis.three;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * OSGB 元数据解析与目录结构校验（§8.6）。
 *
 * <p>覆盖表 8-10 的三个可在本地验证的分支：</p>
 * <ul>
 *   <li>3a 缺 metadata.xml → 2013</li>
 *   <li>目录结构不合规（无 .osgb） → 2013</li>
 *   <li>metadata 正常解析出 SRS 与 SRSOrigin</li>
 * </ul>
 *
 * @author 项目实施组
 */
class OsgbMetadataParserTest {

    private final OsgbMetadataParser parser = new OsgbMetadataParser();

    /**
     * 写一个标准 metadata.xml。
     *
     * @param dir 目录
     * @param srs 坐标系
     * @param origin 原点
     * @return 文件路径
     * @throws Exception 写失败
     */
    private Path writeMetadata(Path dir, String srs, String origin) throws Exception {
        Files.createDirectories(dir);
        Path f = dir.resolve("metadata.xml");
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<ModelMetadata version=\"1.0\">\n"
                + "  <SRS>" + srs + "</SRS>\n"
                + "  <SRSOrigin>" + origin + "</SRSOrigin>\n"
                + "</ModelMetadata>\n";
        Files.write(f, xml.getBytes(StandardCharsets.UTF_8));
        return f;
    }

    @Test
    @DisplayName("P201-1 正常解析 SRS 与 SRSOrigin")
    void parsesMetadata(@TempDir Path dir) throws Exception {
        writeMetadata(dir, "EPSG:4490", "100,200,300");
        OsgbMetadataParser.OsgbMetadata meta = parser.parse(dir);
        assertThat(meta.getSrs()).isEqualTo("EPSG:4490");
        assertThat(meta.getSrsOrigin()).containsExactly(100.0, 200.0, 300.0);
    }

    @Test
    @DisplayName("P201-2 分支 3a：缺 metadata.xml → 2013")
    void missingMetadataFails(@TempDir Path dir) throws Exception {
        // 只有 osgb，没有 metadata.xml
        Files.createDirectories(dir.resolve("Data/Tile_001"));
        Files.write(dir.resolve("Data/Tile_001/Tile_001.osgb"), new byte[]{1, 2, 3});
        assertThatThrownBy(() -> parser.parse(dir))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.ARCHIVE_INVALID));
    }

    @Test
    @DisplayName("P201-3 metadata 在子目录也能找到（递归查找）")
    void findsMetadataRecursively(@TempDir Path dir) throws Exception {
        writeMetadata(dir.resolve("Data"), "EPSG:4490", "0,0,0");
        OsgbMetadataParser.OsgbMetadata meta = parser.parse(dir);
        assertThat(meta.getSrs()).isEqualTo("EPSG:4490");
    }

    @Test
    @DisplayName("P201-4 目录结构校验：无 .osgb → 2013")
    void noOsgbFilesFails(@TempDir Path dir) throws Exception {
        writeMetadata(dir, "EPSG:4490", "0,0,0");
        assertThatThrownBy(() -> parser.validateStructure(dir))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.ARCHIVE_INVALID));
    }

    @Test
    @DisplayName("P201-5 目录结构校验：找到多个 .osgb 文件")
    void countsOsgbFiles(@TempDir Path dir) throws Exception {
        writeMetadata(dir, "EPSG:4490", "0,0,0");
        for (int i = 1; i <= 3; i++) {
            Path tile = dir.resolve("Data/Tile_00" + i);
            Files.createDirectories(tile);
            Files.write(tile.resolve("Tile_00" + i + ".osgb"), new byte[]{1, 2, 3});
        }
        assertThat(parser.validateStructure(dir)).isEqualTo(3);
    }

    @Test
    @DisplayName("P201-6 缺 SRSOrigin 时默认 [0,0,0]")
    void missingOriginDefaultsZero(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir);
        Files.write(dir.resolve("metadata.xml"),
                ("<?xml version=\"1.0\"?><ModelMetadata><SRS>EPSG:4490</SRS></ModelMetadata>")
                        .getBytes(StandardCharsets.UTF_8));
        OsgbMetadataParser.OsgbMetadata meta = parser.parse(dir);
        assertThat(meta.getSrsOrigin()).containsExactly(0.0, 0.0, 0.0);
    }
}