package com.ruoyi.gis.task.handler;

import com.ruoyi.gis.cad.GdalCliRunner;
import com.ruoyi.gis.common.GisErrorCode;
import com.ruoyi.gis.three.IfcFloorParser;
import com.ruoyi.gis.task.TaskContext;
import com.ruoyi.gis.task.TaskHandler;
import com.ruoyi.gis.task.TaskType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * BIM（IFC）转换与楼层解析处理器（WBS-P204 / API-308）。
 *
 * <p>依据：详细设计 §8.7。目标定位很明确：<b>能加载、能按楼层显隐、能查构件属性，
 * 不做构件级运维</b>。因此流程比 OSGB 短，但多一个楼层解析步骤。</p>
 *
 * <h3>处理链路（§8.7 步骤 2—7）</h3>
 * <pre>
 *   解析 IFC（楼层 + 构件统计）→ 转换 glTF（外部转换器）
 *   → 抽取构件属性 → 按锚点计算场景变换 → 校验产物 → 迁移 → 登记楼层与构件索引
 * </pre>
 *
 * <h3>楼层解析不依赖 ifcopenshell</h3>
 * IFC 是 ISO-10303-21 文本格式，楼层信息在 {@code IfcBuildingStorey} 实体行，
 * 由 {@link IfcFloorParser} 行级解析即可，无需引入几百 MB 的 ifcopenshell
 * 及其 JNI 依赖。几何转换（转 glTF）仍需要外部转换器。
 *
 * <h3>异常分支（表 8-12）</h3>
 * <ul>
 *   <li>3a IFC 版本不受支持或文件损坏 → 2001</li>
 *   <li>3b 无 IfcBuildingStorey → floors 为空，<b>仍可加载</b></li>
 *   <li>4a 构件数超过 50 万 → 降低属性抽取精度</li>
 *   <li>5a 锚点越界 → 2010</li>
 * </ul>
 *
 * @author 项目实施组
 */
@Component
public class BimConvertHandler implements TaskHandler {

    private static final Logger log = LoggerFactory.getLogger(BimConvertHandler.class);

    /**
     * 转换产物文件名。
     *
     * <p>IfcConvert 按输出文件名的扩展名决定格式，所以必须给 .glb；
     * 给目录它既无法推断格式，也无法在目录内自动命名。</p>
     */
    private static final String GLTF_FILE_NAME = "model.glb";

    /** 中国境内经纬度范围（§4.7 同源约束，分支 5a） */
    private static final double MIN_LON = 73.0;
    private static final double MAX_LON = 136.0;
    private static final double MIN_LAT = 3.0;
    private static final double MAX_LAT = 54.0;

    private final GdalCliRunner gdal;
    private final IfcFloorParser floorParser;

    @Value("${gis.data.root:/data}")
    private String dataRoot;

    /** IFC → glTF 转换器（默认 ifc2gltf；未安装时任务明确失败） */
    @Value("${gis.three.bim-converter:ifc2gltf}")
    private String bimConverter;

    public BimConvertHandler(GdalCliRunner gdal, IfcFloorParser floorParser) {
        this.gdal = gdal;
        this.floorParser = floorParser;
    }

    @Override
    public TaskType supportType() {
        return TaskType.BIM_CONVERT;
    }

    @Override
    public void handle(TaskContext context) throws Exception {
        String ifcPath = readParam(context, "assetPath");
        String layerCode = readParam(context, "layerCode");
        double[] anchor = readAnchor(context);

        Path workDir = Files.createTempDirectory("bim-task-");
        try {
            // 1) 解析 IFC（分支 3a/3b/4a 在解析器内处理）
            context.progress(10, "解析 IFC");
            IfcFloorParser.IfcParseResult parsed = floorParser.parse(Path.of(ifcPath));
            context.checkpoint("读取元信息完成");
            log.info("IFC 解析：{} 个楼层，{} 个构件", parsed.getFloors().size(), parsed.getEntityCount());

            // 2) 锚点越界检查（分支 5a）
            assertAnchorValid(context, anchor);

            // 3) 转换 glTF（外部转换器）
            context.progress(30, "转换 glTF");
            Path gltfDir = workDir.resolve("gltf");
            Files.createDirectories(gltfDir);
            runConverter(context, Path.of(ifcPath), gltfDir);
            context.checkpoint("外部命令结束后");

            // 4) 校验产物非空（§8.7 步骤 6）
            context.progress(70, "校验产物");
            assertProductNotEmpty(context, gltfDir);

            // 5) 写楼层与构件索引（§8.7 表 8-11）
            context.progress(80, "生成楼层与构件索引");
            writeFloors(gltfDir, parsed);
            writeComponents(gltfDir, parsed);
            writeSceneTransform(gltfDir, anchor);

            // 6) 迁移到 /data/3dtiles/{layerCode}/（先 .tmp 再 rename）
            context.progress(90, "迁移产物");
            Path targetDir = Path.of(dataRoot, "3dtiles", layerCode);
            if (Files.exists(targetDir)) {
                throw context.fail(GisErrorCode.LAYER_DUPLICATE,
                        "目标目录已存在同名三维图层：" + layerCode + "，请改名或先下线");
            }
            Path tmpDir = Path.of(dataRoot, "3dtiles", layerCode + ".tmp");
            deleteQuietly(tmpDir);
            Files.createDirectories(tmpDir.getParent());
            copyTree(gltfDir, tmpDir);
            Files.move(tmpDir, targetDir, StandardCopyOption.ATOMIC_MOVE);
            context.checkpoint("产物迁移完成");

            context.progress(100, "完成");
            log.info("BIM 转换完成：layer={}，{} 个楼层，锚点=[{},{},{}]，产物 {}",
                    layerCode, parsed.getFloors().size(), anchor[0], anchor[1], anchor[2], targetDir);
        } finally {
            deleteQuietly(workDir);
        }
    }

    /**
     * 锚点越界检查（分支 5a → 2010）。
     *
     * @param context 上下文
     * @param anchor  [lon, lat, height, rotation]
     */
    private void assertAnchorValid(TaskContext context, double[] anchor) {
        if (anchor[0] < MIN_LON || anchor[0] > MAX_LON || anchor[1] < MIN_LAT || anchor[1] > MAX_LAT) {
            throw context.fail(GisErrorCode.GEOMETRY_EMPTY_OR_OUT_OF_BOUNDS,
                    String.format("BIM 锚点越界：[%.4f, %.4f] 超出中国境内范围，请检查经纬度顺序",
                            anchor[0], anchor[1]));
        }
    }

    /**
     * 调用 IFC → glTF 转换器。
     *
     * @param context 上下文
     * @param ifc     IFC 文件
     * @param outDir  输出目录
     */
    private void runConverter(TaskContext context, Path ifc, Path outDir) {
        // IfcConvert 的用法是位置参数：IfcConvert <input.ifc> [<output>]
        // 输出格式由扩展名决定（.glb → 二进制 glTF），**没有 -i / -o 选项**。
        //
        // 早先这里拼的是 "-i <ifc> -o <dir>"，实测 IfcConvert 直接打印 usage 后退出，
        // 而且退出码是 0——产物校验才发现目录是空的。这类"参数对不上但工具不报错"
        // 的情况最难查，所以这里同时把产物校验留在后面做兜底（见 assertProductNotEmpty）。
        //
        // 输出必须落到文件而不是目录：早先传目录，就算工具接受也无法确定输出格式。
        // 这里固定输出到 outDir/model.glb，同目录下还会写 floors.json /
        // components.json / scene.json（见 writeFloors 等），目录结构保持不变。
        List<String> cmd = new ArrayList<>();
        cmd.add(bimConverter);
        cmd.add(ifc.toString());
        cmd.add(outDir.resolve(GLTF_FILE_NAME).toString());
        try {
            gdal.run(cmd, "IFC 转 glTF");
        } catch (com.ruoyi.gis.common.GisBizException e) {
            throw context.fail(GisErrorCode.EXTERNAL_TOOL_FAILED,
                    "IFC 转换失败（转换器：" + bimConverter + "）：" + e.resolveMessage());
        }
    }

    /**
     * 校验产物非空（§8.7 步骤 6："校验产物非空"）。
     *
     * @param context 上下文
     * @param dir     产物目录
     * @throws IOException 扫描失败
     */
    private void assertProductNotEmpty(TaskContext context, Path dir) throws IOException {
        long count;
        try (var walk = Files.walk(dir)) {
            count = walk.filter(Files::isRegularFile).count();
        }
        if (count == 0) {
            throw context.fail(GisErrorCode.CONVERT_PRODUCT_INVALID,
                    "BIM 转换产物为空，请检查 IFC 文件是否完整或转换器版本");
        }
        log.debug("BIM 产物校验：{} 个文件", count);
    }

    /**
     * 写楼层列表（§8.7 表 8-11：图元数据的 floors 字段）。
     *
     * @param dir    产物目录
     * @param parsed 解析结果
     * @throws IOException 写失败
     */
    private void writeFloors(Path dir, IfcFloorParser.IfcParseResult parsed) throws IOException {
        Map<String, Object> floors = new LinkedHashMap<>();
        floors.put("floors", parsed.getFloors());
        Files.writeString(dir.resolve("floors.json"),
                com.alibaba.fastjson2.JSON.toJSONString(floors));
    }

    /**
     * 写构件索引（§8.7 表 8-11 + 分支 4a 降精度）。
     *
     * @param dir    产物目录
     * @param parsed 解析结果
     * @throws IOException 写失败
     */
    private void writeComponents(Path dir, IfcFloorParser.IfcParseResult parsed) throws IOException {
        Map<String, Object> idx = new LinkedHashMap<>();
        idx.put("entityCount", parsed.getEntityCount());
        // 分支 4a：构件超 50 万时只记录统计，不做逐构件属性抽取
        idx.put("reducedPrecision", parsed.isReducedPrecision());
        idx.put("note", parsed.isReducedPrecision()
                ? "构件数超过 50 万，已降低属性抽取精度（仅保留 GlobalId 与类型）"
                : "完整属性抽取");
        Files.writeString(dir.resolve("components.json"),
                com.alibaba.fastjson2.JSON.toJSONString(idx));
    }

    /**
     * 写场景变换（§8.7 步骤 5：按锚点计算场景变换矩阵）。
     *
     * <p>glTF/3D Tiles 使用 ECEF 坐标，锚点决定模型在地球上的位置与朝向。
     * 这里只记录锚点参数，实际变换矩阵由 Cesium 侧根据 modelMatrix 应用——
     * 后端生成矩阵反而会限制前端自由度（§8.7 表 8-11 明确锚点参数存
     * gis_task.params_json 与图层元数据，用于重算定位与误差排查）。</p>
     *
     * @param dir    产物目录
     * @param anchor 锚点
     * @throws IOException 写失败
     */
    private void writeSceneTransform(Path dir, double[] anchor) throws IOException {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("anchor", Map.of(
                "longitude", anchor[0],
                "latitude", anchor[1],
                "height", anchor[2],
                "rotation", anchor.length > 3 ? anchor[3] : 0.0));
        t.put("note", "锚点参数由前端 Cesium modelMatrix 应用，后端不生成矩阵以保留前端自由度");
        Files.writeString(dir.resolve("scene.json"),
                com.alibaba.fastjson2.JSON.toJSONString(t));
    }

    /**
     * 读取锚点参数（分支 5a 越界检查用）。
     *
     * @param context 上下文
     * @return [lon, lat, height, rotation]
     */
    private double[] readAnchor(TaskContext context) {
        com.alibaba.fastjson2.JSONObject root =
                com.alibaba.fastjson2.JSON.parseObject(context.getParamsJson());
        Object raw = root.get("anchor");
        if (raw == null) {
            throw context.fail(GisErrorCode.PARAM_MISSING,
                    "缺少 anchor 参数（BIM 必须指定锚点经纬度与高程才能正确定位）");
        }
        try {
            if (raw instanceof java.util.Map<?, ?> m) {
                double lon = Double.parseDouble(String.valueOf(m.get("longitude")));
                double lat = Double.parseDouble(String.valueOf(m.get("latitude")));
                double h = m.get("height") == null ? 0 : Double.parseDouble(String.valueOf(m.get("height")));
                double rot = m.get("rotation") == null ? 0 : Double.parseDouble(String.valueOf(m.get("rotation")));
                return new double[]{lon, lat, h, rot};
            }
            if (raw instanceof java.util.List<?> list && list.size() >= 2) {
                double lon = Double.parseDouble(String.valueOf(list.get(0)));
                double lat = Double.parseDouble(String.valueOf(list.get(1)));
                double h = list.size() > 2 ? Double.parseDouble(String.valueOf(list.get(2))) : 0;
                double rot = list.size() > 3 ? Double.parseDouble(String.valueOf(list.get(3))) : 0;
                return new double[]{lon, lat, h, rot};
            }
        } catch (NumberFormatException e) {
            throw context.fail(GisErrorCode.PARAM_INVALID, "anchor 参数不是合法数字");
        }
        throw context.fail(GisErrorCode.PARAM_INVALID,
                "anchor 格式应为 {longitude, latitude, height, rotation} 或 [lon, lat, height, rotation]");
    }

    /**
     * 递归复制目录树。
     *
     * @param src  源
     * @param dest 目标
     * @throws IOException 失败
     */
    private void copyTree(Path src, Path dest) throws IOException {
        try (var walk = Files.walk(src)) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                Path target = dest.resolve(src.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(p, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    /**
     * 递归删除（失败不抛）。
     *
     * @param dir 目录
     */
    private void deleteQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (var walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // 忽略
                }
            });
        } catch (IOException ignored) {
            // 忽略
        }
    }

    /**
     * 读取任务参数。
     *
     * @param context 上下文
     * @param key     键
     * @return 值
     */
    private String readParam(TaskContext context, String key) {
        com.alibaba.fastjson2.JSONObject root =
                com.alibaba.fastjson2.JSON.parseObject(context.getParamsJson());
        Object v = root.get(key);
        if (v == null || String.valueOf(v).isBlank()) {
            throw context.fail(GisErrorCode.PARAM_MISSING, "任务参数缺少字段：" + key);
        }
        return String.valueOf(v);
    }
}