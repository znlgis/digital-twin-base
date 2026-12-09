package com.ruoyi.gis.three;

import com.ruoyi.gis.common.GisBizException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 3D Tiles 产物校验（检查点 C2，§8.6 步骤 6）。
 *
 * <p>背景：实测 3d-tiles-tools@0.5.4 没有 validate 子命令、analyze 对非法输入仍 exit 0，
 * 无法作为校验依据。因此按 3D Tiles 1.0 规范自行实现必需字段校验。</p>
 *
 * @author 项目实施组
 */
class TilesetValidatorTest {

    private final TilesetValidator validator = new TilesetValidator();

    /**
     * 写 tileset.json。
     *
     * @param dir  目录
     * @param json 内容
     * @return 路径
     * @throws Exception 写失败
     */
    private Path write(Path dir, String json) throws Exception {
        Files.createDirectories(dir);
        Path f = dir.resolve("tileset.json");
        Files.write(f, json.getBytes(StandardCharsets.UTF_8));
        return f;
    }

    @Test
    @DisplayName("P201-7 合法 tileset 通过校验")
    void validTilesetPasses(@TempDir Path dir) throws Exception {
        Path f = write(dir, "{\"asset\":{\"version\":\"1.0\"},\"geometricError\":500,"
                + "\"root\":{\"boundingVolume\":{\"box\":[0,0,0,100,0,0,0,100,0,0,0,100]},"
                + "\"geometricError\":0}}");
        TilesetValidator.Result r = validator.validate(f);
        assertThat(r.isPassed()).as(String.join(";", r.getErrors())).isTrue();
        assertThat(r.getTileCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("P201-8 缺 asset.version → 校验失败")
    void missingVersionFails(@TempDir Path dir) throws Exception {
        Path f = write(dir, "{\"asset\":{},\"geometricError\":500,"
                + "\"root\":{\"boundingVolume\":{\"box\":[0,0,0,1,0,0,0,1,0,0,0,1]},\"geometricError\":0}}");
        TilesetValidator.Result r = validator.validate(f);
        assertThat(r.isPassed()).isFalse();
        assertThat(r.getErrors()).anyMatch(e -> e.contains("asset.version"));
    }

    @Test
    @DisplayName("P201-9 缺 root → 校验失败")
    void missingRootFails(@TempDir Path dir) throws Exception {
        Path f = write(dir, "{\"asset\":{\"version\":\"1.0\"},\"geometricError\":500}");
        TilesetValidator.Result r = validator.validate(f);
        assertThat(r.isPassed()).isFalse();
        assertThat(r.getErrors()).anyMatch(e -> e.contains("root"));
    }

    @Test
    @DisplayName("P201-10 boundingVolume.box 数字个数错误 → 失败")
    void badBoxFails(@TempDir Path dir) throws Exception {
        Path f = write(dir, "{\"asset\":{\"version\":\"1.0\"},\"geometricError\":500,"
                + "\"root\":{\"boundingVolume\":{\"box\":[0,0,0,100]},\"geometricError\":0}}");
        TilesetValidator.Result r = validator.validate(f);
        assertThat(r.isPassed()).isFalse();
        assertThat(r.getErrors()).anyMatch(e -> e.contains("12 个数字"));
    }

    @Test
    @DisplayName("P201-11 content 引用的瓦片文件不存在 → 失败")
    void missingContentFileFails(@TempDir Path dir) throws Exception {
        Path f = write(dir, "{\"asset\":{\"version\":\"1.0\"},\"geometricError\":500,"
                + "\"root\":{\"boundingVolume\":{\"box\":[0,0,0,1,0,0,0,1,0,0,0,1]},"
                + "\"geometricError\":0,\"content\":{\"uri\":\"tile_0.b3dm\"}}}");
        TilesetValidator.Result r = validator.validate(f);
        assertThat(r.isPassed()).isFalse();
        assertThat(r.getErrors()).anyMatch(e -> e.contains("瓦片文件不存在"));
    }

    @Test
    @DisplayName("P201-12 content 引用的文件存在 → 通过")
    void existingContentFilePasses(@TempDir Path dir) throws Exception {
        Files.write(dir.resolve("tile_0.b3dm"), new byte[]{1, 2, 3});
        Path f = write(dir, "{\"asset\":{\"version\":\"1.0\"},\"geometricError\":500,"
                + "\"root\":{\"boundingVolume\":{\"box\":[0,0,0,1,0,0,0,1,0,0,0,1]},"
                + "\"geometricError\":0,\"content\":{\"uri\":\"tile_0.b3dm\"}}}");
        TilesetValidator.Result r = validator.validate(f);
        assertThat(r.isPassed()).as(String.join(";", r.getErrors())).isTrue();
        assertThat(r.getContentCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("P201-13 递归校验 children")
    void validatesChildrenRecursively(@TempDir Path dir) throws Exception {
        Path f = write(dir, "{\"asset\":{\"version\":\"1.0\"},\"geometricError\":500,"
                + "\"root\":{\"boundingVolume\":{\"box\":[0,0,0,1,0,0,0,1,0,0,0,1]},"
                + "\"geometricError\":100,\"children\":["
                + "{\"geometricError\":0}"
                + "]}}");
        TilesetValidator.Result r = validator.validate(f);
        assertThat(r.isPassed()).isFalse();
        // 子节点缺 boundingVolume
        assertThat(r.getErrors()).anyMatch(e -> e.contains("children[0]") && e.contains("boundingVolume"));
    }

    @Test
    @DisplayName("P201-14 validateOrThrow 抛 2015")
    void validateOrThrowRaises2015(@TempDir Path dir) throws Exception {
        Path f = write(dir, "{\"asset\":{\"version\":\"1.0\"}}");
        assertThatThrownBy(() -> validator.validateOrThrow(f))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode().getCode())
                        .isEqualTo(2015));
    }
}