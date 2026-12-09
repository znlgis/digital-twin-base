package com.ruoyi.gis.three;

import com.ruoyi.gis.common.GisBizException;
import com.ruoyi.gis.common.GisErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 3D Tiles 产物校验器（检查点 C2，详细设计 §8.6 步骤 6）。
 *
 * <h3>为什么自己实现而不依赖 3d-tiles-tools</h3>
 * 实测 {@code 3d-tiles-tools@0.5.4} <b>没有 {@code validate} 子命令</b>
 * （§8.6 代码 8-5 写的是 {@code 3d-tiles-tools validate}，与实际版本不符），
 * 其 {@code analyze} 子命令对非法 tileset 仍返回 exit 0 且不产出报告，
 * <b>无法作为校验依据</b>。与其依赖不可靠的外部工具，不如按 3D Tiles 1.0 规范
 * 直接校验必需字段——这才是检查点 C2 真正要保证的东西。
 *
 * <h3>校验项（3D Tiles 1.0 规范必需字段）</h3>
 * <ul>
 *   <li>{@code asset.version} 必须存在且为 1.x</li>
 *   <li>{@code geometricError} 必须存在且 ≥ 0</li>
 *   <li>{@code root} 必须存在，且递归每层都要有 {@code boundingVolume} 与 {@code geometricError}</li>
 *   <li>{@code boundingVolume} 必须是 box / sphere / region 之一，且数值个数正确</li>
 *   <li>引用的 {@code content.uri} 文件必须真实存在（防"tileset 指向不存在的瓦片"）</li>
 * </ul>
 *
 * @author 项目实施组
 */
@Component
public class TilesetValidator {

    private static final Logger log = LoggerFactory.getLogger(TilesetValidator.class);

    /**
     * 校验结果。
     */
    public static class Result {
        private int tileCount;
        private int contentCount;
        private final List<String> errors = new ArrayList<>();
        private final List<String> warnings = new ArrayList<>();

        public boolean isPassed() { return errors.isEmpty(); }
        public int getTileCount() { return tileCount; }
        public int getContentCount() { return contentCount; }
        public List<String> getErrors() { return errors; }
        public List<String> getWarnings() { return warnings; }
    }

    /**
     * 校验 tileset.json。
     *
     * @param tilesetPath tileset.json 路径
     * @return 校验结果
     */
    public Result validate(Path tilesetPath) {
        Result result = new Result();
        if (tilesetPath == null || !Files.exists(tilesetPath)) {
            result.errors.add("tileset.json 不存在");
            return result;
        }
        com.alibaba.fastjson2.JSONObject root;
        try {
            String text = Files.readString(tilesetPath, StandardCharsets.UTF_8);
            root = com.alibaba.fastjson2.JSON.parseObject(text);
        } catch (IOException e) {
            result.errors.add("tileset.json 读取失败：" + e.getMessage());
            return result;
        } catch (RuntimeException e) {
            result.errors.add("tileset.json 不是合法 JSON：" + e.getMessage());
            return result;
        }
        if (root == null) {
            result.errors.add("tileset.json 内容为空");
            return result;
        }

        // 1) asset.version
        var asset = root.getJSONObject("asset");
        if (asset == null) {
            result.errors.add("缺少必需字段 asset");
        } else {
            String version = asset.getString("version");
            if (version == null || version.isBlank()) {
                result.errors.add("asset.version 缺失");
            } else if (!version.startsWith("1.")) {
                result.errors.add("不支持的 3D Tiles 版本：" + version + "（期望 1.x）");
            }
        }

        // 2) 顶层 geometricError
        Double topGe = root.getDouble("geometricError");
        if (topGe == null) {
            result.errors.add("缺少必需字段 geometricError");
        } else if (topGe < 0) {
            result.errors.add("geometricError 不能为负：" + topGe);
        }

        // 3) root 递归校验
        var rootTile = root.getJSONObject("root");
        if (rootTile == null) {
            result.errors.add("缺少必需字段 root");
        } else {
            Path baseDir = tilesetPath.getParent();
            validateTile(rootTile, baseDir, "root", result, 0);
        }

        if (result.isPassed()) {
            log.info("tileset 校验通过：{} 个 tile，{} 个 content", result.tileCount, result.contentCount);
        } else {
            log.warn("tileset 校验失败：{} 个错误", result.errors.size());
        }
        return result;
    }

    /**
     * 递归校验 tile。
     *
     * @param tile     tile 对象
     * @param baseDir  基准目录（解析相对 uri）
     * @param path     路径（用于错误定位）
     * @param result   结果
     * @param depth    深度
     */
    private void validateTile(com.alibaba.fastjson2.JSONObject tile, Path baseDir,
                              String path, Result result, int depth) {
        if (depth > 32) {
            result.errors.add(path + "：层级过深（>32），可能是循环引用");
            return;
        }
        result.tileCount++;

        // boundingVolume
        var bv = tile.getJSONObject("boundingVolume");
        if (bv == null) {
            result.errors.add(path + "：缺少 boundingVolume");
        } else {
            validateBoundingVolume(bv, path, result);
        }

        // geometricError（叶子可为 0 但必须存在）
        if (tile.getDouble("geometricError") == null) {
            result.errors.add(path + "：缺少 geometricError");
        }

        // content 引用文件必须存在
        var content = tile.getJSONObject("content");
        if (content != null) {
            result.contentCount++;
            String uri = content.getString("uri");
            if (uri == null || uri.isBlank()) {
                result.errors.add(path + "：content 缺少 uri");
            } else if (!uri.startsWith("http://") && !uri.startsWith("https://")) {
                Path ref = baseDir.resolve(uri).normalize();
                if (!Files.exists(ref)) {
                    result.errors.add(path + "：引用的瓦片文件不存在：" + uri);
                }
            }
            // content.boundingVolume 可选；若存在也校验
            var cbv = content.getJSONObject("boundingVolume");
            if (cbv != null) {
                validateBoundingVolume(cbv, path + ".content", result);
            }
        }

        // children
        var children = tile.getJSONArray("children");
        if (children != null) {
            for (int i = 0; i < children.size(); i++) {
                var child = children.getJSONObject(i);
                if (child == null) {
                    result.errors.add(path + ".children[" + i + "]：不是对象");
                    continue;
                }
                validateTile(child, baseDir, path + ".children[" + i + "]", result, depth + 1);
            }
        }
    }

    /**
     * 校验 boundingVolume（必须是 box / sphere / region 之一，数值个数正确）。
     *
     * @param bv     包围体
     * @param path   路径
     * @param result 结果
     */
    private void validateBoundingVolume(com.alibaba.fastjson2.JSONObject bv, String path, Result result) {
        var box = bv.getJSONArray("box");
        var sphere = bv.getJSONArray("sphere");
        var region = bv.getJSONArray("region");
        if (box != null) {
            // box 是 12 个数字（中心 xyz + 三个半轴向量）
            if (box.size() != 12) {
                result.errors.add(path + ".boundingVolume.box 应为 12 个数字，实际 " + box.size());
            }
            return;
        }
        if (sphere != null) {
            if (sphere.size() != 4) {
                result.errors.add(path + ".boundingVolume.sphere 应为 4 个数字，实际 " + sphere.size());
            }
            return;
        }
        if (region != null) {
            if (region.size() != 6) {
                result.errors.add(path + ".boundingVolume.region 应为 6 个数字，实际 " + region.size());
            }
            return;
        }
        result.errors.add(path + ".boundingVolume 必须是 box / sphere / region 之一");
    }

    /**
     * 校验并抛出业务异常（供 handler 使用）。
     *
     * @param tilesetPath tileset.json 路径
     */
    public void validateOrThrow(Path tilesetPath) {
        Result r = validate(tilesetPath);
        if (!r.isPassed()) {
            throw new GisBizException(GisErrorCode.CONVERT_PRODUCT_INVALID,
                    "3D Tiles 产物校验失败（C2）：" + String.join("；", r.getErrors()));
        }
    }
}
