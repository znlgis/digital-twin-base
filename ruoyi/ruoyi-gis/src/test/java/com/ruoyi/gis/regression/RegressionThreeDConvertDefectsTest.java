package com.ruoyi.gis.regression;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 三维转换链路的历史缺陷回归（#20 #21 #22 #23）。
 *
 * <p>这四个缺陷全部是<b>装上真转换器、跑真任务</b>才暴露的：
 * 单测里的 mock 永远看不到"外部工具的 CLI 到底长什么样"，
 * 手写的 IFC 样本也不会经过中文转义。CI 绿、单测绿，任务照样跑不通。</p>
 *
 * <p>因此这里锁的是与外部工具之间的<b>契约</b>：命令参数形态，
 * 以及 IFC 文本的解码。这类断言很朴素，但正好是回退时最先被破坏的东西。</p>
 *
 * @author 项目实施组
 */
class RegressionThreeDConvertDefectsTest {

    /**
     * 定位仓库根目录（从测试运行目录向上找 .git）。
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
     * 读源文件。
     *
     * @param rel 相对仓库根的路径
     * @return 内容
     * @throws Exception 读失败
     */
    private String read(String rel) throws Exception {
        Path p = repoRoot().resolve(rel);
        assertThat(p).as("文件必须存在：" + rel).exists();
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    /* --------------------- #20 3dtile 的 CLI 与文档不符 */

    @Test
    @DisplayName("#20 3dtile 必须用 -f osgb + -c JSON 字符串，不能用 --draco/--ktx2/-s/--offset")
    void defect20_threeDtileCliMatchesRealTool() throws Exception {
        // 回退修复会让它变红：3dtile 报 "Found argument --draco which wasn't expected"，
        // 任务在 C1 检查点失败，转换永远产不出 tileset.json。
        String handler = read("ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/task/handler/OsgbConvertHandler.java");

        // 必需：输入格式参数。真实工具把 --format 标为 required，缺了直接打印 usage 退出。
        assertThat(handler)
                .as("必须显式传 -f osgb（真实工具 required 参数）")
                .contains("cmd.add(\"-f\")")
                .contains("cmd.add(\"osgb\")");

        // 必需：偏移量走 tile config JSON。真实工具没有 --offset 选项。
        assertThat(handler)
                .as("偏移量必须写进 tile config JSON（-c），而不是 --offset 选项")
                .contains("buildTileConfig");

        // 反证：不能出现真实工具不认识的参数。
        assertThat(handler)
                .as("不得再出现 --draco（真实参数是 --enable-draco，且要按版本开关）")
                .doesNotContain("cmd.add(\"--draco\")");
        assertThat(handler)
                .as("不得再出现 --ktx2（真实参数是 --enable-texture-compress）")
                .doesNotContain("cmd.add(\"--ktx2\")");
        assertThat(handler)
                .as("不得再出现 --offset 选项（偏移量在 tile config 里）")
                .doesNotContain("cmd.add(\"--offset\")");

        // 压缩开关必须可按版本关闭：只有旧版二进制（v0.4）的环境要能跑通。
        assertThat(handler)
                .as("压缩开关必须是配置项，否则只有 old binary 的环境只能关掉重写代码")
                .contains("gis.three.enable-draco")
                .contains("gis.three.enable-ktx2");
    }

    @Test
    @DisplayName("#20 -c 传的必须是 JSON 字符串本身，不能是文件路径")
    void defect20_tileConfigIsJsonStringNotPath() throws Exception {
        // 回退修复会让它变红：3dtile 把路径当 JSON 解析，报 "config error --> <路径>"，
        // 然后退回默认配置——偏移量被静默丢弃，模型整体漂移到错误位置。
        String handler = read("ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/task/handler/OsgbConvertHandler.java");
        assertThat(handler)
                .as("-c 必须直接拼 JSON 文本（含 offset 字段），不能写成临时文件路径")
                .contains("\\\"offset\\\":[%.3f,%.3f,%.3f]");
    }

    @Test
    @DisplayName("#24 3dtile 的输入必须是含 Data/ 的父目录，不能是 Data 目录本身")
    void defect24_osgbInputIsParentOfDataDir() throws Exception {
        // 回退修复会让它变红：工具内部固定拼 dir.join("Data")，
        // 传 Data 目录会让它去找 Data/Data → 报 "dir ... not exist"，
        // 什么都不产出，C2 检查点报 2015「转换器未生成 tileset.json」。
        // 这个错误信息很有迷惑性，看着像转换器坏了，其实只是入参层级错了一层。
        String handler = read("ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/task/handler/OsgbConvertHandler.java");
        assertThat(handler)
                .as("输入必须直接取 dataDir，不能再 resolve(\"Data\")")
                .contains("Path input = dataDir;");
        assertThat(handler)
                .as("不得把 Data 目录当输入传给工具")
                .doesNotContain("Path input = dataDir.resolve(\"Data\");");
    }

    /* ------------------- #21 IfcConvert 的参数形态错误 */

    @Test
    @DisplayName("#21 IfcConvert 用位置参数（input output），没有 -i/-o")
    void defect21_ifcConvertUsesPositionalArgs() throws Exception {
        // 回退修复会让它变红：IfcConvert 打印 usage 后退出（易被当成成功），
        // 产物目录为空，只剩一条"转换器未生成任何文件"。
        String handler = read("ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/task/handler/BimConvertHandler.java");
        assertThat(handler)
                .as("不得再用 -i / -o 选项（IfcConvert 不认）")
                .doesNotContain("cmd.add(\"-i\")")
                .doesNotContain("cmd.add(\"-o\")");
        assertThat(handler)
                .as("输出必须是带扩展名的文件（.glb），否则工具无法推断格式")
                .contains("GLTF_FILE_NAME");
    }

    /* --------------------- #22 IFC 中文未解码 */

    @Test
    @DisplayName("#22 IFC 中文楼层名必须解码 \\X2\\...\\X0\\ 转义，否则前端显示乱码")
    void defect22_ifcStepStringDecoded() throws Exception {
        // 回退修复会让它变红：floors.json 里出现 "\\X2\\4E005C42\\X0\\" 而不是"一层"。
        // 手写 IFC 样本直接写中文、不经过转义，所以单测一直看不到这个问题。
        String parser = read("ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/three/IfcFloorParser.java");
        // 注意：只断言"方法存在"是无效的——把调用去掉、方法留着，测试照样绿。
        // 负向验证时正是这么踩的：改成 return t; 之后测试仍然通过。
        // 所以必须断言"调用点"，而不是"方法定义"。
        assertThat(parser)
                .as("unquote 必须真的调用解码（只留方法定义会被漏掉）")
                .contains("return decodeStepString(t);");
        assertThat(parser)
                .as("必须支持 UTF-16 形式的 \\X2\\ 转义（中文走这条）")
                .contains("\\\\X2\\\\");
    }

    /* ------------------ #23 任务失败不回写终态 */

    @Test
    @DisplayName("#23 任务派发必须捕获 Throwable，且失败回写自身不能带崩线程")
    void defect23_dispatcherCatchesThrowable() throws Exception {
        // 回退修复会让它变红：Error（OutOfMemoryError 等）不是 Exception，
        // 逃出 catch 后执行线程直接死亡——任务永远停在 RUNNING，
        // 既没有 markFailed 也没有任何日志，现场只剩"进度卡在某个百分比"。
        String dispatcher = read("ruoyi/ruoyi-gis/src/main/java/com/ruoyi/gis/task/TaskDispatcher.java");
        assertThat(dispatcher)
                .as("必须捕获 Throwable，否则 Error 会让任务永久卡 RUNNING")
                .contains("catch (Throwable");
        assertThat(dispatcher)
                .as("失败态回写必须包一层，避免 markFailed 自己抛异常导致日志丢失")
                .contains("markFailedSafely");
    }
}