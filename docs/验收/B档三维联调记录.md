# B 档：三维 / BIM / 地形端到端联调记录

> 执行日期：2026-12-14 ｜ 环境：本机 Windows + Docker
> 后端：ruoyi-admin.jar --gis.role=worker（app/worker 分离，任务派发只在 worker 角色装配）
> 结论：BIM 链路完整跑通并产出真实产物；OSGB 与地形验证了「参数契约」与「缺工具降级」两条路径

---

## 一、为什么之前说「本机缺转换器」

这三个任务类型都要调用**外部命令行工具**，本机一个都没有：

| 任务 | 处理器 | 需要的外部工具 | 本机初始状态 |
| --- | --- | --- | --- |
| OSGB_CONVERT | OsgbConvertHandler | 3dtile（fanvanzh/3dtiles） | 无 |
| BIM_CONVERT | BimConvertHandler | IfcConvert（IfcOpenShell） | 无 |
| TERRAIN_BUILD | TerrainBuildHandler | ctb-tile | 无 |

本机当时只有 GDAL 3.13.3（ogr2ogr / gdalinfo），所以二维的 SHP/CAD/影像链路能跑，
三维这三条链路完全没跑过。

---

## 二、装了哪些工具

| 工具 | 版本 | 来源 | 大小 |
| --- | --- | --- | --- |
| 3dtile | v0.4（2021） | GitHub Release 3dtile.zip | 12.4 MB |
| IfcConvert | 0.8.5 | GitHub Release ifcconvert-0.8.5-win64.zip | 20.5 MB |
| ifcopenshell | 0.9.0.post1 | pip（用于**生成**真实 IFC 测试数据） | - |

> 3dtiles 官方 Release 最新只到 v0.4（2021 年），新版（Rust+C++ 重写）需自行用
> cargo build --release + vcpkg 构建。本机没有 Rust 工具链，用的是 v0.4。
> 这一点直接决定了后面发现的 CLI 缺陷。

---

## 三、装完才发现：handler 的 CLI 参数与真实工具对不上

这是 B 档最有价值的部分。**单测里 mock 掉外部工具，永远看不到真实 CLI 长什么样。**

### 缺陷 #20：3dtile 的参数形态与设计文档不符

设计文档 §8.6 代码 8-5 写的命令序列：

```
3dtiles -i ${ASSET_DIR}/Data -o ${WORK_DIR}/tiles --draco --ktx2 -s ${SRS} --offset x y z
```

实测真实工具的 --help：

```
USAGE: 3dtile.exe [FLAGS] [OPTIONS] --format <osgb,shape,gltf,b3dm> --input <FILE> --output <FILE>
  -f, --format    Set input format（required）
  -i, --input     Set the input file
  -o, --output    Set the out file
  -c, --tile config json <config>    Set the tile config
```

| 文档 / 原代码 | 真实工具 |
| --- | --- |
| （未传） | -f osgb **必填**，缺了直接打印 usage 退出 |
| --draco | --enable-draco（新版）；v0.4 **没有** |
| --ktx2 | --enable-texture-compress（新版）；v0.4 **没有** |
| -s SRS | **不存在**，坐标系来自 metadata.xml |
| --offset x y z | **不存在**，偏移量在 -c 的 JSON 里 |

实测证据（旧参数被 clap 直接拒绝）：

```
$ 3dtile -i in -o out --draco --ktx2 -s EPSG:4490 --offset 0 0 0
error: Found argument --draco which was not expected
```

另外 -c 收的是 **JSON 字符串本身**，不是文件路径：传路径会报
config error --> <路径>，然后**退回默认配置继续跑**——偏移量被静默丢弃，
模型整体漂移到错误位置，而转换要跑很久，返工代价极高。

### 缺陷 #21：IfcConvert 用位置参数，不是 -i/-o

原代码拼的是 IfcConvert -i <ifc> -o <dir>。真实用法：

```
Usage: IfcConvert [options] <input.ifc> [<output>]
```

两个问题：
1. -i / -o 不被识别，工具打印 usage 后退出（**退出码 0**，很容易被当成成功）；
2. 输出必须是**带扩展名的文件**（.glb 决定格式），传目录无法推断格式。

### 缺陷 #22：IFC 中文楼层名没解码

修好 #21、跑通真实转换后，floors.json 里是这样的：

```json
{"name":"\X2\4E005C42\X0\"}
```

IFC（ISO-10303-21 STEP）的非 ASCII 文本不直接写 UTF-8，而是编码成
\X2\hhhh...\X0\（UTF-16 十六进制）。原来的 unquote 只去单引号、不解码转义，
于是楼层控件里显示的就是这串乱码。

**为什么单测一直是绿的**：手写的测试样本直接写中文，根本不经过转义。
只有用 ifcopenshell 生成的真实文件才会触发。

### 缺陷 #23：任务失败时终态回写会带崩线程

联调时任务停在 RUNNING / 30% 不动，日志里**什么都没有**。排查过程：

1. DB 里 progress 已写 30，说明 handler 跑到了 progress(30)；
2. gis-task-worker 线程在转储里**一个都没有**；
3. 日志里没有 ERROR、没有 markFailed、没有异常栈。

根因在派发器的 catch 结构：

```java
} catch (Exception e) {
    taskMapper.markFailed(...);   // 如果这句抛异常……
    log.error(...);               // ……这句永远不执行，线程直接死
}
```

两个问题叠加：
- **只 catch Exception**：Error（OutOfMemoryError、NoClassDefFoundError 等）不是 Exception
  的子类，逃出 catch 后执行线程死亡，任务永远停在 RUNNING；
- **失败回写写在 catch 里且排在日志前**：回写自己抛异常时，连一条日志都留不下。

表现就是「进度卡在某个百分比、什么线索都没有」——最难排查的一类。

修复：补 catch (Throwable)，并把回写包成 markFailedSafely（回写失败也只记日志，
保证异常现场一定留下痕迹）。

---

## 四、验证结果

### 4.1 BIM：完整跑通

用 ifcopenshell 生成 3 层带几何的 IFC（楼板 + 每层 4 面墙），经 API 提交真实任务：

| 项 | 结果 |
| --- | --- |
| 任务状态 | SUCCESS / 100% |
| IfcConvert 调用 | 日志可见「执行 GDAL 命令：IfcConvert.exe <ifc> <out>/model.glb」 |
| 产物 | model.glb 23.3 KB、floors.json、components.json、scene.json |
| 楼层解析 | 一层 / 二层 / 三层，高程 0.0 / 4.0 / 8.0 **正确** |
| 中文解码 | 修复前为 STEP 转义串 → 修复后为「一层」 |

### 4.2 OSGB：参数契约已验证，真实数据缺失

| 项 | 结果 |
| --- | --- |
| 旧命令被工具拒绝 | error: Found argument --draco which was not expected |
| 新命令参数被接受 | 只报数据缺失（metadata.xml is missing），**说明参数形态正确** |
| handler 走到 C1 检查点 | 任务 FAILED / 25% / 转换 3D Tiles（C1） |
| handler 走到 C2 检查点 | 任务 FAILED / 75% / 转换器未生成 tileset.json |
| ~~真实 OSGB 到 3D Tiles 成功路径~~ | **已补齐**：找到官方测试瓦片并跑通，见第七节 |

C2 报 2015 是正确行为：占位 .osgb 不是合法二进制，3dtile 产不出 tileset.json，
handler 如实报「产物不完整」而不是假装成功。

### 4.3 地形：缺工具时降级正确

ctb-tile 是 C++ 项目（cesium-terrain-builder），**Windows 无预编译版**；
GDAL 3.13 的 gdal raster tile 不支持 Cesium Terrain 输出格式；
gdal2srtmtiles.py 已随 GDAL 3.x 移除。

提交真实地形任务的实测结果：

```
status=FAILED  progress=10  step=检查地形切片工具  error_code=2014
message=未找到地形切片工具 ctb-tile。请安装 ctb-tile 或改用 gdal2srtmtiles，
        并通过 gis.terrain.bin 指定可执行文件路径（本机无工具时无法生成地形瓦片）
```

**这是设计要求的行为**：缺工具时明确失败 + 可操作提示，
不静默跳过、不生成假产物、不永久卡在 PENDING。

> 注：地形 handler 的 CLI 与 ctb-tile 的真实参数是**一致**的，
> 不像 #20 / #21 那样需要改。

---

## 五、回归测试

新增 RegressionThreeDConvertDefectsTest（5 例），锁住：#20 参数形态、#20 中 -c 传 JSON 字符串、
#21 位置参数、#22 STEP 解码、#23 Throwable 捕获。

**做了负向验证**：
- 第一次断言写得太弱（只查方法存在），回退后测试**仍然绿** → 改成断言调用点；
- 再回退（return decodeStepString(t) 改成 return t）→ 测试**变红**（1 Failure）

---

## 六、仍未覆盖（如实标注）

| 项 | 原因 |
| --- | --- |
| 真实 OSGB 到 3D Tiles 成功路径 | 无真实 OSGB 倾斜摄影数据；自造占位数据无法通过转换器校验 |
| Draco / KTX2 压缩实际生效 | v0.4 不支持；新版需自行编译（本机无 Rust 工具链） |
| 地形瓦片真实生成 | Windows 无 ctb-tile 二进制 |
| 大规模模型转换耗时与内存 | 需真实量级数据 |

> 已把压缩开关做成配置项（gis.three.enable-draco / gis.three.enable-ktx2，默认 true），
> 只有旧版二进制的环境可以关掉跑通，而不是必须改代码。
---

## 七、补充：找到真实三维测试数据后的复验（2026-12-14 追加）

上一轮标注「真实 OSGB 数据缺失」的缺口已补齐。按格式各找了一份真实小样本，
放在 `deploy/samples/3d/`（共 0.92 MB，来源与用法见该目录 README）。

### 7.1 数据来源

| 格式 | 来源 | 大小 |
| --- | --- | --- |
| OSGB | fanvanzh/3dtiles 官方测试数据 data/test/test.osgb | 22.7 KB |
| IFC | buildingSMART IFC4.x 规范模型（4 个） | 2.6-3.5 KB |
| glTF | Khronos glTF-Sample-Assets（Box / Duck） | 119 KB |
| 3D Tiles | CesiumGS/3d-tiles-samples（龙模型 2 级 LOD） | 307 KB |
| DEM | NASA SRTM 30m，天山一带，起伏 629 m | 436 KB |

### 7.2 复验结果

| 项 | 上轮结论 | 本轮实测 |
| --- | --- | --- |
| OSGB 到 3D Tiles 成功路径 | 未验证 | **SUCCESS / 100%**，产出 tileset.json + b3dm 16.7 KB |
| OSGB 平台任务 | 到 C2 报 2015 | **SUCCESS**（修复缺陷 #24 后） |
| BIM 平台任务 | 自造 IFC 跑通 | **SUCCESS**（换成官方 IFC4 模型） |
| 3D Tiles 加载 | demo 数据 | 官方 LOD 样本 + 本项目转换产物，均通过 TilesetValidator |
| DEM | 自制 64x64 占位 | 真实 SRTM，起伏 629 m |

### 7.3 本轮新发现的缺陷 #24

用真实数据跑 OSGB 任务时暴露：**handler 传给 3dtile 的是 `<解包根>/Data`，
而工具要的是含 `Data/` 的父目录**。工具内部固定拼 `dir.join("Data")`，
于是去找 `Data/Data`，必然失败。

迷惑之处在于错误信息：C2 检查点报「转换器未生成 tileset.json」，
看着像转换器坏了或数据有问题，实际只是入参目录层级错了一层。
同一份数据手工敲命令能成功，正是顺着这个差异定位到的。

已修复并补回归用例（#24），做了负向验证（改回旧写法测试立即变红）。

> **教训**：占位数据能验证「失败路径对不对」，但验证不了「成功路径通不通」。
> 这一轮三个真实缺陷（#20 CLI 参数、#21 IfcConvert 参数、#24 入参目录）
> 全都是装上真工具、喂真数据之后才暴露的，用占位数据一律看不见。
