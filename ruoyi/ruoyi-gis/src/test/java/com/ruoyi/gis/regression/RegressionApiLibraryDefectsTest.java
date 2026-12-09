package com.ruoyi.gis.regression;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.open.OpenApiSignatureService;
import com.ruoyi.gis.three.IfcFloorParser;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.PrecisionModel;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 接口与库类历史缺陷回归（#12 #13 #14 #18 #19）。
 *
 * <p>这些缺陷都曾在联调中真实发生过，且都是「看起来像别的问题」的类型：
 * 错误码全是 500、主键莫名冲突、带 body 的请求全部验签失败、
 * 库的构造期强校验、IFC 参数位置漂移。</p>
 *
 * @author 项目实施组
 */
class RegressionApiLibraryDefectsTest {

    /**
     * 定位仓库根目录。
     *
     * @return 仓库根
     */
    private Path repoRoot() {
        Path p = Path.of("").toAbsolutePath();
        for (int i = 0; i < 6 && p != null; i++) {
            if (Files.exists(p.resolve(".git"))) {
                return p;
            }
            p = p.getParent();
        }
        throw new IllegalStateException("找不到仓库根目录");
    }

    /**
     * 读文件。
     *
     * @param rel 相对路径
     * @return 内容
     * @throws Exception 读失败
     */
    private String read(String rel) throws Exception {
        Path p = repoRoot().resolve(rel);
        assertThat(p).as("文件必须存在：" + rel).exists();
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    /* ------------------- #12 业务错误码全变成 500 */

    @Test
    @DisplayName("#12 GisBizException 必须有全局处理器，业务码才能透传到前端")
    void defect12_globalHandlerMapsBusinessCodes() throws Exception {
        // 回退修复会让它变红：若移除 GisExceptionHandler，
        // 前端拿到的永远是 code=500，无法做精确提示（如 2020 分片缺失）。
        String handler = read("ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/config/GisExceptionHandler.java");
        assertThat(handler)
                .as("必须存在针对 GisBizException 的全局处理器")
                .contains("@ExceptionHandler(GisBizException.class)");
        assertThat(handler)
                .as("必须把业务码写进响应体，而不是统一 500")
                .contains("code.getCode()");
    }

    @Test
    @DisplayName("#12 业务异常必须携带原始错误码（不是 500）")
    void defect12_bizExceptionCarriesRealCode() {
        GisBizException e = new GisBizException(GisErrorCode.CHUNK_MISSING, "分片缺失");
        assertThat(e.getErrorCode().getCode())
                .as("业务异常必须保留真实错误码，前端才能按码提示")
                .isEqualTo(2020);
    }

    /* ------------------- #13 主键冲突（序列未推进） */

    @Test
    @DisplayName("#13 必须记录序列未推进的缺陷，且要素插入由数据库生成主键")
    void defect13_sequenceResyncDocumented() throws Exception {
        // 该缺陷的修复是一组 setval 运维语句，没有常驻代码逻辑。
        // 因此锁定两件事：文档有记录 + 插入路径不自造 ID。
        String statusDoc = read("docs/项目状态总览.md");
        assertThat(statusDoc)
                .as("状态文档必须记录该缺陷及根因（序列未推进）")
                .contains("序列");

        String svc = read("ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/service/GisFeatureService.java");
        assertThat(svc)
                .as("INSERT 必须用 RETURNING 取数据库生成的主键")
                .contains("returning fid");
    }

    /* ------------------- #14 带 body 请求验签失败 */

    @Test
    @DisplayName("#14 bodyOf 必须真的从 RuoYi 的 RepeatedlyRequestWrapper 读到 body（行为测试）")
    void defect14_readsBodyFromRuoyiWrapper() throws Exception {
        // 【为什么是行为测试而不是源码断言】
        // 首版写成「源码里包含 RepeatedlyRequestWrapper 字符串」，
        // 变异验证把它抓了出来：把 instanceof 条件改成 if (false) 后
        // 字符串仍在文件里（在强转语句中），测试照样通过。
        // 源码文本断言可以被死代码满足。改为真调用 bodyOf()。
        String body = "{\"hello\":\"world\"}";

        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        ServletInputStream in = new ServletInputStream() {
            private final ByteArrayInputStream src =
                    new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));

            @Override
            public boolean isFinished() {
                return src.available() == 0;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener listener) {
                // 同步读取，无需实现
            }

            @Override
            public int read() {
                return src.read();
            }
        };
        when(request.getInputStream()).thenReturn(in);

        var wrapper = new com.ruoyi.common.filter.RepeatedlyRequestWrapper(request, response);

        var itc = new com.ruoyi.gis.open.OpenApiInterceptor(null, null);
        var m = com.ruoyi.gis.open.OpenApiInterceptor.class
                .getDeclaredMethod("bodyOf", HttpServletRequest.class);
        m.setAccessible(true);
        Object got = m.invoke(itc, wrapper);

        assertThat(got)
                .as("必须从 RuoYi 包装器读到真实 body；空串说明 instanceof 判定失效")
                .isEqualTo(body);
    }

    @Test
    @DisplayName("#14 签名算法必须把 body 的 MD5 纳入 canonical（否则 body 可被篡改）")
    void defect14_signatureCoversBody() throws Exception {
        OpenApiSignatureService svc = new OpenApiSignatureService();
        set(svc, "ttlSeconds", 300L);
        set(svc, "appSecretsConfig", "k=s");

        String base = svc.sign("POST", "/open/v1/p", "", "", "k", "1700000000000", "n", "s");
        String withBody = svc.sign("POST", "/open/v1/p", "", "{\"a\":1}", "k", "1700000000000", "n", "s");
        assertThat(withBody)
                .as("body 变化必须导致签名变化，否则请求体可被中间人篡改")
                .isNotEqualTo(base);
    }

    /**
     * 反射设置字段（模拟 @Value 注入）。
     *
     * @param o    对象
     * @param name 字段名
     * @param v    值
     */
    private static void set(Object o, String name, Object v) {
        try {
            Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            f.set(o, v);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /* ------------------- #18 JTS LinearRing 构造期强校验 */

    @Test
    @DisplayName("#18 JTS 的 LinearRing 构造时就拒绝未闭合环")
    void defect18_jtsRejectsUnclosedRingAtConstruction() {
        // 这条不是「修复测试」，而是把库的硬约束固化成回归：
        // 若将来有人写测试期望「构造一个未闭合环」，会立刻明白为什么做不到。
        Coordinate[] open = new Coordinate[]{
                new Coordinate(113.0, 23.0),
                new Coordinate(113.1, 23.0),
                new Coordinate(113.1, 23.1),
                new Coordinate(113.0, 23.1)
        };
        assertThatThrownBy(() -> new LinearRing(open, new PrecisionModel(), 0))
                .as("JTS 在构造期就校验闭合，无法通过公开 API 造出未闭合环")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("closed");
    }

    @Test
    @DisplayName("#18 已闭合环可以正常构造（证明上一条不是配置问题）")
    void defect18_closedRingConstructs() {
        Coordinate[] closed = new Coordinate[]{
                new Coordinate(113.0, 23.0),
                new Coordinate(113.1, 23.0),
                new Coordinate(113.1, 23.1),
                new Coordinate(113.0, 23.1),
                new Coordinate(113.0, 23.0)
        };
        LinearRing ring = new LinearRing(closed, new PrecisionModel(), 0);
        GeometryFactory f = new GeometryFactory();
        assertThat(f.createPolygon(ring).isValid()).isTrue();
    }

    /* ------------------- #19 IFC 楼层高程全为 0 */

    @Test
    @DisplayName("#19 IFC 楼层高程必须按语义解析（不能固定位置取参数）")
    void defect19_ifcElevationParsedSemantically(@TempDir Path dir) throws Exception {
        // 回退修复会让它变红：若改回固定位置正则（把 CompositionType 当 Elevation），
        // 三个楼层的高程都会变成 0，下面的断言失败。
        String ifc = "ISO-10303-21;\nHEADER;\nFILE_SCHEMA(('IFC4'));\nENDSEC;\nDATA;\n"
                + "#21=IFCBUILDINGSTOREY('A',#2,'F1',$,$,$,.ELEMENT.,0.);\n"
                + "#22=IFCBUILDINGSTOREY('B',#2,'F2',$,$,$,.ELEMENT.,4.2);\n"
                + "#23=IFCBUILDINGSTOREY('C',#2,'F3',$,$,$,.ELEMENT.,8.4);\n"
                + "ENDSEC;\nEND-ISO-10303-21;\n";
        Path f = dir.resolve("floors.ifc");
        Files.write(f, ifc.getBytes(StandardCharsets.UTF_8));

        IfcFloorParser.IfcParseResult r = new IfcFloorParser().parse(f);

        assertThat(r.getFloors()).hasSize(3);
        List<Map<String, Object>> floors = r.getFloors();
        assertThat(((Number) floors.get(0).get("elevation")).doubleValue())
                .as("一层高程必须是 0.0").isEqualTo(0.0);
        assertThat(((Number) floors.get(1).get("elevation")).doubleValue())
                .as("二层高程必须是 4.2，而非被 CompositionType 干扰成 0").isEqualTo(4.2);
        assertThat(((Number) floors.get(2).get("elevation")).doubleValue())
                .as("三层高程必须是 8.4").isEqualTo(8.4);
    }

    @Test
    @DisplayName("#19 IFC4 在 CompositionType 前插入 LongName 时高程仍正确（参数位置漂移）")
    void defect19_ifcLongNameShiftStillWorks(@TempDir Path dir) throws Exception {
        String ifc = "ISO-10303-21;\nHEADER;\nFILE_SCHEMA(('IFC4'));\nENDSEC;\nDATA;\n"
                + "#21=IFCBUILDINGSTOREY('A',#2,'F1',$,$,$,'LongName',.ELEMENT.,12.5);\n"
                + "ENDSEC;\nEND-ISO-10303-21;\n";
        Path f = dir.resolve("longname.ifc");
        Files.write(f, ifc.getBytes(StandardCharsets.UTF_8));

        IfcFloorParser.IfcParseResult r = new IfcFloorParser().parse(f);
        assertThat(r.getFloors()).hasSize(1);
        assertThat(((Number) r.getFloors().get(0).get("elevation")).doubleValue())
                .as("参数位置漂移时高程仍应正确")
                .isEqualTo(12.5);
    }
}
