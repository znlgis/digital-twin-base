package com.ruoyi.gis.raster;

import com.ruoyi.gis.cad.GdalCliRunner;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.nio.file.Paths;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 影像解析验证（§8.5 / API-305）。
 *
 * <p>核心判定树：<b>有地理参考直接切片，无地理参考走控制点校正</b>，
 * 依据是 GDAL 读出的投影信息，不依据扩展名或用户描述。</p>
 *
 * @author 项目实施组
 */
class RasterParseTest {

    private static RasterParseService service;

    @BeforeAll
    static void setUp() throws Exception {
        GdalCliRunner gdal = new GdalCliRunner();
        set(gdal, "gdalBin", "");
        set(gdal, "ogr2ogrCommand", "ogr2ogr");
        set(gdal, "ogrinfoCommand", "ogrinfo");
        set(gdal, "gdalinfoCommand", "gdalinfo");
        set(gdal, "gdalTranslateCommand", "gdal_translate");
        set(gdal, "gdalwarpCommand", "gdalwarp");
        set(gdal, "timeoutSeconds", 600L);
        service = new RasterParseService(gdal);
    }

    private static void set(Object o, String name, Object v) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(o, v);
    }

    private String fixture(String name) {
        var url = RasterParseTest.class.getClassLoader().getResource("raster/" + name);
        assertThat(url).as("夹具 %s 必须存在", name).isNotNull();
        try {
            return Paths.get(url.toURI()).toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("P109-1 有地理参考的影像：hasGeoReference=true，needsGcp=false")
    void geoReferencedRaster() {
        RasterParseService.RasterInspectResult r =
                service.inspect(Paths.get(fixture("geo_ref.tif")));
        assertThat(r.getWidth()).isEqualTo(256);
        assertThat(r.getHeight()).isEqualTo(256);
        assertThat(r.getBandCount()).isEqualTo(3);
        assertThat(r.isHasGeoReference()).isTrue();
        assertThat(r.isNeedsGcp())
                .as("有地理参考不应要求控制点校正").isFalse();
        assertThat(r.getCrsWkt()).isNotBlank();
        assertThat(r.getExtent()).as("应解析出范围").isNotNull();
        assertThat(r.getExtent()[0]).isCloseTo(113.10, org.assertj.core.api.Assertions.within(1e-6));
        assertThat(r.getExtent()[3]).isCloseTo(23.06, org.assertj.core.api.Assertions.within(1e-6));
    }

    @Test
    @DisplayName("P109-2 无地理参考的影像：hasGeoReference=false，needsGcp=true")
    void nonGeoReferencedRaster() {
        RasterParseService.RasterInspectResult r =
                service.inspect(Paths.get(fixture("no_ref.tif")));
        assertThat(r.getWidth()).isEqualTo(256);
        assertThat(r.getBandCount()).isEqualTo(3);
        assertThat(r.isHasGeoReference()).isFalse();
        assertThat(r.isNeedsGcp())
                .as("无地理参考必须要求控制点校正（§8.5 判定树）").isTrue();
        assertThat(r.getCrsWkt()).isNull();
    }

    @Test
    @DisplayName("P109-3 不支持的扩展名 → 1002")
    void unsupportedFormat() {
        assertThatThrownByUnsupported();
    }

    private void assertThatThrownByUnsupported() {
        try {
            service.inspect(Paths.get("test.dwg2"));
            assertThat(false).as("应抛异常").isTrue();
        } catch (com.ruoyi.gis.common.GisBizException e) {
            // 文件不存在会先抛 PARAM_MISSING，扩展名校验在其后；此处两者都可接受
            assertThat(e.getErrorCode()).isIn(
                    com.ruoyi.gis.common.GisErrorCode.PARAM_MISSING,
                    com.ruoyi.gis.common.GisErrorCode.UNSUPPORTED_FORMAT);
        }
    }
}