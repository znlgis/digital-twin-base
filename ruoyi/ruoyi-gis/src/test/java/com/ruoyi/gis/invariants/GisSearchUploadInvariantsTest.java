package com.ruoyi.gis.invariants;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.domain.GisUploadChunk;
import com.ruoyi.gis.mapper.GisUploadMapper;
import com.ruoyi.gis.search.SearchService;
import com.ruoyi.gis.search.SpatialSearchService;
import com.ruoyi.gis.upload.UploadService;
import com.ruoyi.gis.upload.ZipGuard;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("GIS 检索与上传不变量")
class GisSearchUploadInvariantsTest {

    private final SearchService searchService = new SearchService(null);
    private final SpatialSearchService spatialSearch = new SpatialSearchService(searchService);

    @Test
    @DisplayName("地名检索：关键字空白必须 1004，不能把空串拼进 SQL")
    void searchRejectsBlankKeyword() {
        assertThatThrownBy(() -> searchService.searchPlace("   ", null, null))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_MISSING));
        assertThatThrownBy(() -> searchService.searchFuzzy("\t", null))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_MISSING));
    }

    @Test
    @DisplayName("地名检索：type 只接受 road / place")
    void searchRejectsUnknownPlaceType() {
        assertThatThrownBy(() -> searchService.searchPlace("祖庙", "village", null))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.ENUM_INVALID));
    }

    @Test
    @DisplayName("区划统计：adcode 空白必须 1004")
    void regionStatsRejectsBlankAdcode() {
        assertThatThrownBy(() -> searchService.regionStats("  ", null))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_MISSING));
    }

    @Test
    @DisplayName("缓冲检索：半径上限 50000 米（防全表扫描）")
    void bufferSearchRejectsOversizeRadius() {
        assertThatThrownBy(() -> spatialSearch.searchBuffer("POINT (113 23)", 60000.0, List.of()))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_INVALID));
    }

    @Test
    @DisplayName("缓冲检索：半径必须大于 0")
    void bufferSearchRejectsNonPositiveRadius() {
        assertThatThrownBy(() -> spatialSearch.searchBuffer("POINT (113 23)", 0.0, List.of()))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_INVALID));
    }

    @Test
    @DisplayName("叠加检索：主图层必填")
    void overlayRequiresPrimaryLayer() {
        assertThatThrownBy(() -> spatialSearch.searchOverlay(null, List.of(1L), "intersects"))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_MISSING));
    }

    @Test
    @DisplayName("叠加检索：关联图层集合不能为空")
    void overlayRequiresRelatedLayers() {
        assertThatThrownBy(() -> spatialSearch.searchOverlay(1L, List.of(), "intersects"))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_MISSING));
    }

    @Test
    @DisplayName("分片上传：分片大小下限 64KB")
    void initChunkRejectsTinyChunkSize(@TempDir Path dir) throws Exception {
        UploadService service = uploadService(mock(GisUploadMapper.class), dir);
        assertThatThrownBy(() -> service.initChunk("a.zip", 10_000L, 1024L, null, "tester"))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_INVALID));
    }

    @Test
    @DisplayName("分片上传：fileSize 必须大于 0")
    void initChunkRejectsZeroFileSize(@TempDir Path dir) throws Exception {
        UploadService service = uploadService(mock(GisUploadMapper.class), dir);
        assertThatThrownBy(() -> service.initChunk("a.zip", 0L, null, null, "tester"))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.PARAM_INVALID));
    }

    @Test
    @DisplayName("分片上传：扩展名白名单拦截可执行文件")
    void initChunkRejectsDisallowedExtension(@TempDir Path dir) throws Exception {
        UploadService service = uploadService(mock(GisUploadMapper.class), dir);
        assertThatThrownBy(() -> service.initChunk("a.exe", 1_000L, null, null, "tester"))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.UNSUPPORTED_FORMAT));
    }

    @Test
    @DisplayName("分片合并：存在缺失分片时必须 2020（不能带着空洞合并）")
    void mergeRejectsMissingChunks(@TempDir Path dir) throws Exception {
        GisUploadMapper mapper = mock(GisUploadMapper.class);
        GisUploadChunk chunk = new GisUploadChunk();
        chunk.setUploadId("up_x");
        chunk.setFileName("a.zip");
        chunk.setFileSize(10L);
        chunk.setChunkTotal(2);
        chunk.setChunkDone(0);
        chunk.setChunkBitmap("00");
        chunk.setStatus("INIT");
        when(mapper.selectChunkById("up_x")).thenReturn(chunk);

        UploadService service = uploadService(mapper, dir);
        assertThatThrownBy(() -> service.mergeChunks("up_x", null, "tester"))
                .isInstanceOf(GisBizException.class)
                .satisfies(e -> assertThat(((GisBizException) e).getErrorCode())
                        .isEqualTo(GisErrorCode.CHUNK_MISSING));
    }

    @Test
    @DisplayName("魔数校验：伪造 TIFF 头被 2019 拒绝")
    void magicRejectsBogusTiff(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("fake.tif");
        Files.write(file, "this is not a tiff".getBytes(StandardCharsets.UTF_8));
        Throwable thrown = assertMagicThrows(uploadService(mock(GisUploadMapper.class), dir), file, "tif");
        assertThat(thrown).isInstanceOf(GisBizException.class);
        assertThat(((GisBizException) thrown).getErrorCode()).isEqualTo(GisErrorCode.FILE_INTEGRITY_FAILED);
    }

    @Test
    @DisplayName("魔数校验：伪造 IFC 头被 2019 拒绝")
    void magicRejectsBogusIfc(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("fake.ifc");
        Files.write(file, "NOT-AN-IFC-FILE".getBytes(StandardCharsets.UTF_8));
        Throwable thrown = assertMagicThrows(uploadService(mock(GisUploadMapper.class), dir), file, "ifc");
        assertThat(thrown).isInstanceOf(GisBizException.class);
        assertThat(((GisBizException) thrown).getErrorCode()).isEqualTo(GisErrorCode.FILE_INTEGRITY_FAILED);
    }

    private static UploadService uploadService(GisUploadMapper mapper, Path root) throws Exception {
        UploadService service = new UploadService(mapper, new ZipGuard());
        set(service, "dataRoot", root.toString());
        set(service, "defaultChunkSize", 8388608L);
        set(service, "maxFileSize", 2147483648L);
        return service;
    }

    private static void set(Object target, String name, Object value) throws Exception {
        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Throwable assertMagicThrows(UploadService service, Path file, String ext) {
        try {
            var method = UploadService.class.getDeclaredMethod("assertMagic", Path.class, String.class);
            method.setAccessible(true);
            method.invoke(service, file, ext);
            return null;
        } catch (InvocationTargetException e) {
            return e.getCause();
        } catch (ReflectiveOperationException e) {
            return e;
        }
    }
}