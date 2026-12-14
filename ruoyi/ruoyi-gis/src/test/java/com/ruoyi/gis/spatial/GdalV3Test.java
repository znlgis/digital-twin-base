package com.ruoyi.gis.spatial;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.spatial.model.ReadRequest;
import com.ruoyi.gis.spatial.SpatialIoService;
import com.ruoyi.gis.spatial.impl.OguLayerConverter;
import com.ruoyi.gis.spatial.impl.OguSpatialIoServiceImpl;
import com.ruoyi.gis.spatial.impl.TransformService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V3 技术验证：原生 GDAL 与 JNI 绑定版本匹配（FileGDB 场景）。
 *
 * <p>验证口径（方案 §3.8 表 3-11）：容器内加载 GDAL 引擎读取 FileGDB。
 * <b>不通过时的应对</b>：默认关闭 FileGDB，改为 SHP/GeoPackage 路线。</p>
 *
 * <h3>实测环境结论（2026-12-14 复核）</h3>
 * <ul>
 *   <li>GDAL 命令行：3.13.3（OSGeo4W），OpenFileGDB 驱动可用 → 结构/要素数/EPSG 可读（V3-2、V3-5）；</li>
 *   <li>JNI（org.gdal:gdal 3.13.0）：org.gdal.gdal.gdalJNI 静态块加载的库名是
 *       {@code gdalalljni}（javap 证实），不是 {@code gdal}；</li>
 *   <li>OSGeo4W 的 bin 下只有 gdal312.dll / gdal313.dll（GDAL C 库，gdalalljni.dll 依赖它），
 *       全盘搜不到 gdalalljni*.dll / gdaljni*.dll；JVM 的 java.library.path 也只有 JDK bin → JNI 不可用。</li>
 * </ul>
 *
 * <p>因此本测试按「分级验收」组织：</p>
 * <ol>
 *   <li>命令行通道（V3-2：GdalCmdUtil 读结构；V3-5：ogrinfo -json 断言要素数=3、EPSG:4490、OpenFileGDB 驱动）
 *       默认运行 —— 这是 JNI 缺失时 FileGDB 数据可读的替代证据；</li>
 *   <li>环境契约（V3-4）默认运行 —— JNI 可用则读出完整图层，不可用则受控失败（SpatialException + 业务错误码）；</li>
 *   <li>JNI 通道（V3-3）打 {@code @Tag("environment")}：默认 mvn test 由父 pom surefire excludedGroups 排除（不执行、
 *       不计入跳过）；进入 {@code -Penv} 才跑，若仍缺原生库则明确 abort 并给出补齐入口。
 *       台账见 {@code scripts/invariants/env-ledger.json}，守卫 {@code scripts/invariants/checks/skip-ledger.mjs}。</li>
 * </ol>
 *
 * @author 项目实施组
 */
class GdalV3Test {

    private static final String GDB_NAME = "sample_gdb.gdb";
    private static final String LAYER_NAME = "sample_poi";

    private static Path gdbPath;
    private static boolean jniAvailable;

    @BeforeAll
    static void setUp() throws URISyntaxException {
        var url = GdalV3Test.class.getClassLoader().getResource("spatial/" + GDB_NAME);
        if (url != null) {
            gdbPath = Paths.get(url.toURI());
        }
        jniAvailable = isJniAvailable();
    }

    /**
     * 探测 org.gdal JNI 原生桥是否可加载（不影响其它用例）。
     *
     * <p>原生库名不是 "gdal"：org.gdal:gdal 3.13.0 的 gdalJNI 静态块调用的是
     * {@code System.loadLibrary("gdalalljni")}；旧式 SWIG 逐模块构建为 gdaljni。
     * 按绑定真实库名探测，避免「库存在却因写错名字被误判为不可用」。</p>
     */
    private static boolean isJniAvailable() {
        for (String lib : new String[]{"gdalalljni", "gdaljni"}) {
            try {
                System.loadLibrary(lib);
                return true;
            } catch (Throwable ignored) {
                // 继续尝试下一个库名；全部失败即认为 JNI 不可用
            }
        }
        return false;
    }

    private static SpatialIoService newService() {
        return new OguSpatialIoServiceImpl(new OguLayerConverter(), new TransformService(),
                new EncodingDetector(), new ShpEncodingStager());
    }

    @Test
    @DisplayName("V3-1 FileGDB 测试数据存在且结构可识别（前提检查）")
    void fileGdbTestDataExists() {
        assertThat(gdbPath).as("测试数据 %s 必须存在（用 ogr2ogr -f OpenFileGDB 生成）", GDB_NAME).isNotNull();
        assertThat(Files.exists(gdbPath)).isTrue();
        assertThat(Files.isDirectory(gdbPath)).as("FileGDB 是目录形态").isTrue();
    }

    @Test
    @DisplayName("V3-2 命令行通道：GdalCmdUtil 可读出 FileGDB 图层结构")
    void gdalCli_canReadFileGdbStructure() {
        try {
            var model = com.znlgis.ogu4j.engine.util.GdalCmdUtil.getGdbDataStructure(gdbPath.toString());
            assertThat(model).as("FileGDB 结构读取不应返回 null").isNotNull();
            assertThat(model.getLayerNames()).as("应识别出 sample_poi 图层")
                    .isNotNull()
                    .contains(LAYER_NAME);
        } catch (NoClassDefFoundError | UnsatisfiedLinkError e) {
            // 命令行通道理论上不需要 JNI，但 OGU4J 的类初始化可能触及原生库；
            // 若走到这里说明 CLI 通道也被 JNI 依赖拖累，属于真实阻塞，必须暴露
            throw new AssertionError("命令行通道受 JNI 依赖影响，FileGDB 路线不可用：" + e.getMessage(), e);
        }
    }

    @Test
    @Tag("environment")
    @DisplayName("V3-3 JNI 通道：GDAL 引擎可读 FileGDB 完整图层（需 gdalalljni 原生桥，默认按 environment 组排除）")
    void gdalJni_canReadFileGdbLayer() throws Exception {
        if (!jniAvailable) {
            // 环境未配置 JNI：默认构建已被 excludedGroups 排除；只有显式 -Penv 且缺原生库才会到这里。
            // 明确 abort 并给出补齐入口，不以"通过"上报，也不伪装成默认运行的跳过。
            org.junit.jupiter.api.Assumptions.abort(
                    "环境未配置 GDAL JNI 原生桥（gdalalljni / gdaljni）。java.library.path="
                    + System.getProperty("java.library.path")
                    + "；补齐步骤与替代证据见 scripts/invariants/env-ledger.json。"
                    + "按方案 §3.8 应对：默认关闭 FileGDB");
            return;
        }
        SpatialIoService service = newService();
        ReadRequest request = ReadRequest.ofFile(gdbPath.toString());
        request.setLayerName(LAYER_NAME);
        var layer = service.read(request);
        assertThat(layer.size()).isEqualTo(3);
        assertThat(layer.getSrid()).isEqualTo(4490);
    }

    @Test
    @DisplayName("V3-4 FileGDB 读取的环境契约：JNI 可用则完整读出，不可用则受控失败（带业务错误码），不得静默返回空/半成品")
    void fileGdbRead_contractHoldsWithOrWithoutJni() {
        SpatialIoService service = newService();
        ReadRequest request = ReadRequest.ofFile(gdbPath.toString());
        request.setLayerName(LAYER_NAME);
        // 无论抛 SpatialException 还是包装后的运行时异常，都必须是"受控失败"，
        // 不允许返回半成品图层（DR-02：worker 启动失败即拒绝拉取任务）
        try {
            var layer = service.read(request);
            assertThat(layer.size()).as("JNI 可用时读取不得返回空图层").isGreaterThan(0);
        } catch (SpatialException e) {
            assertThat(e.getErrorCode())
                    .as("JNI 不可用时必须是受控业务异常（2001 数据解析失败 / 2002 坐标识别失败）")
                    .isIn(GisErrorCode.SPATIAL_PARSE_FAILED, GisErrorCode.CRS_RECOGNIZE_FAILED);
            assertThat(e.getMessage()).as("受控失败必须带可诊断信息").isNotBlank();
        }
    }

    @Test
    @DisplayName("V3-5 命令行替代证据：ogrinfo -json 读出 sample_poi 要素数=3、EPSG:4490、驱动 OpenFileGDB（与 JNI 断言同口径）")
    void gdalCli_jsonMatchesJniExpectations() throws Exception {
        ProcessBuilder pb = new ProcessBuilder("ogrinfo", "-json", "-so", gdbPath.toString(), LAYER_NAME);
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String err = new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(p.waitFor(60, TimeUnit.SECONDS)).as("ogrinfo 必须在 60s 内结束；stderr=" + err).isTrue();
        assertThat(p.exitValue()).as("ogrinfo 退出码必须为 0；stderr=" + err).isZero();

        JSONObject root = JSON.parseObject(out);
        assertThat(root).as("ogrinfo 必须输出 JSON；stdout=" + out).isNotNull();
        assertThat(root.getString("driverShortName")).as("FileGDB 必须由 OpenFileGDB 驱动读取").isEqualTo("OpenFileGDB");
        JSONArray layers = root.getJSONArray("layers");
        assertThat(layers).as("ogrinfo -json 必须输出 layers").isNotNull().hasSize(1);
        JSONObject layer = layers.getJSONObject(0);
        assertThat(layer.getString("name")).isEqualTo(LAYER_NAME);
        assertThat(layer.getIntValue("featureCount"))
                .as("要素数必须与 JNI 用例断言的 layer.size()==3 一致").isEqualTo(3);
        Integer epsg = layer.getJSONArray("geometryFields").getJSONObject(0)
                .getJSONObject("coordinateSystem").getJSONObject("projjson")
                .getJSONObject("id").getInteger("code");
        assertThat(epsg).as("EPSG 代码必须与 JNI 用例断言的 SRID==4490 一致").isEqualTo(4490);
    }
}
