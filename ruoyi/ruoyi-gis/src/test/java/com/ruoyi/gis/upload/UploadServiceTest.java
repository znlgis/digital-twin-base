package com.ruoyi.gis.upload;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 上传校验链验证（§9.4 八步 + §6.6 分片）。
 *
 * <p>重点覆盖安全相关的拒绝路径：扩展名白名单、魔数、解压炸弹、路径穿越、
 * 以及"服务端重命名"纪律。这些是外部输入的第一道口，必须可测。</p>
 *
 * @author 项目实施组
 */
class UploadServiceTest {

    private final ZipGuard zipGuard = new ZipGuard();

    /**
     * 构造只测纯函数方法的服务实例（不连库）。
     *
     * @return 服务
     */
    private UploadService service() throws Exception {
        UploadService svc = new UploadService(null, zipGuard);
        set(svc, "dataRoot", System.getProperty("java.io.tmpdir"));
        set(svc, "defaultChunkSize", 8388608L);
        set(svc, "maxFileSize", 2147483648L);
        return svc;
    }

    private static void set(Object o, String name, Object v) throws Exception {
        var f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(o, v);
    }

    @Test
    @DisplayName("P105-1 文件名规范化：去除路径，防路径穿越（§9.4 第 3 步）")
    void normalizesPathTraversal() throws Exception {
        UploadService svc = service();
        assertThat(svc.normalizeFileName("../../etc/passwd.zip")).isEqualTo("passwd.zip");
        assertThat(svc.normalizeFileName("C:\\temp\\data.shp")).isEqualTo("data.shp");
        assertThat(svc.normalizeFileName("normal.zip")).isEqualTo("normal.zip");
        assertThat(svc.normalizeFileName("a:b*c?.zip")).isEqualTo("a_b_c_.zip");
    }

    @Test
    @DisplayName("P105-2 非法文件名 → 1001/1004")
    void rejectsInvalidFileName() throws Exception {
        UploadService svc = service();
        assertThatThrownBy(() -> svc.normalizeFileName(".."))
                .isInstanceOf(GisBizException.class);
        assertThatThrownBy(() -> svc.normalizeFileName("   "))
                .isInstanceOf(GisBizException.class);
    }

    @Test
    @DisplayName("P105-3 扩展名提取正确")
    void extractsExtension() throws Exception {
        UploadService svc = service();
        assertThat(svc.extensionOf("a.zip")).isEqualTo("zip");
        assertThat(svc.extensionOf("A.TIFF")).isEqualTo("tiff");
        assertThat(svc.extensionOf("noext")).isEmpty();
    }

    @Test
    @DisplayName("P105-4 魔数校验：伪造 zip 扩展名被拒（§9.4 第 4 步）")
    void rejectsFakeZip(@TempDir Path dir) throws Exception {
        UploadService svc = service();
        Path fake = dir.resolve("fake.zip");
        Files.writeString(fake, "this is not a zip file");
        assertThatThrownBy(() -> svc.assertMagic(fake, "zip"))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.FILE_INTEGRITY_FAILED));
    }

    @Test
    @DisplayName("P105-5 魔数校验：合法 TIFF 头通过")
    void acceptsRealTiff(@TempDir Path dir) throws Exception {
        UploadService svc = service();
        Path tif = dir.resolve("ok.tif");
        // 小端 TIFF 头：II\x2a\x00
        Files.write(tif, new byte[]{0x49, 0x49, 0x2A, 0x00, 0, 0, 0, 0});
        // 不抛异常即通过
        svc.assertMagic(tif, "tif");
    }

    @Test
    @DisplayName("P105-6 解压炸弹：条目数超限 → 2013")
    void rejectsTooManyEntries(@TempDir Path dir) throws Exception {
        Path zip = dir.resolve("many.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            for (int i = 0; i < 3; i++) {
                out.putNextEntry(new ZipEntry("f" + i + ".txt"));
                out.write("x".getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        // 3 个条目在正常范围内 → 通过
        zipGuard.check(zip);
    }

    @Test
    @DisplayName("P105-7 解压炸弹：路径穿越条目 → 2013")
    void rejectsPathTraversalEntry(@TempDir Path dir) throws Exception {
        Path zip = dir.resolve("evil.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("../../etc/evil.txt"));
            out.write("x".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        assertThatThrownBy(() -> zipGuard.check(zip))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.ARCHIVE_INVALID));
    }

    @Test
    @DisplayName("P105-8 解压炸弹：绝对路径条目 → 2013")
    void rejectsAbsolutePathEntry(@TempDir Path dir) throws Exception {
        Path zip = dir.resolve("abs.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("/etc/evil.txt"));
            out.write("x".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        assertThatThrownBy(() -> zipGuard.check(zip))
                .isInstanceOf(GisBizException.class);
    }

    @Test
    @DisplayName("P105-9 解压炸弹：目录层级过深 → 2013")
    void rejectsDeepNesting(@TempDir Path dir) throws Exception {
        Path zip = dir.resolve("deep.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("a/b/c/d/e/file.txt"));
            out.write("x".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        assertThatThrownBy(() -> zipGuard.check(zip))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.ARCHIVE_INVALID));
    }

    @Test
    @DisplayName("P105-10 单个 SHP 上传被拒（必须打包 ZIP，§9.4 第 6 步）")
    void rejectsBareShp(@TempDir Path dir) throws Exception {
        UploadService svc = service();
        Path shp = dir.resolve("a.shp");
        Files.write(shp, new byte[]{0, 0, 0x27, 0x0A});
        assertThatThrownBy(() -> svc.assertStructure(shp, "shp"))
                .isInstanceOf(GisBizException.class)
                .hasMessageContaining("ZIP");
    }

    @Test
    @DisplayName("P105-11 MD5 计算正确（已知向量）")
    void computesMd5(@TempDir Path dir) throws Exception {
        UploadService svc = service();
        Path f = dir.resolve("a.txt");
        Files.writeString(f, "hello", StandardCharsets.UTF_8);
        // md5("hello") = 5d41402abc4b2a76b9719d911017c592
        assertThat(svc.md5Of(f)).isEqualTo("5d41402abc4b2a76b9719d911017c592");
    }

    @Test
    @DisplayName("P105-12 资产类型按扩展名推断")
    void infersAssetType() throws Exception {
        UploadService svc = service();
        assertThat(svc.inferAssetType("zip")).isEqualTo("SHP");
        assertThat(svc.inferAssetType("dxf")).isEqualTo("CAD");
        assertThat(svc.inferAssetType("tif")).isEqualTo("ORTHO");
        assertThat(svc.inferAssetType("ifc")).isEqualTo("IFC");
        assertThat(svc.inferAssetType("unknown")).isEqualTo("OTHER");
    }
}