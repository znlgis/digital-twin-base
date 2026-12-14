# 三维格式测试数据

> 位置：deploy/samples/3d/ ｜ 总计 **0.92 MB** ｜ 全部为**真实数据**，来源可查

每一类都是可以直接拿来跑任务或加载的真实样本，不是占位文件。

---

## 一、数据清单

| 格式 | 文件 | 大小 | 来源 | 用途 |
| --- | --- | --- | --- | --- |
| **OSGB** | osgb/Data/Tile_000_L16_0/Tile_000_L16_0.osgb | 22.7 KB | fanvanzh/3dtiles 官方测试数据 | 倾斜摄影转换输入 |
| **IFC** | ifc/wall-extruded-solid.ifc 等 4 个 | 2.6-3.5 KB | buildingSMART IFC4.x 规范模型 | BIM 转换输入 |
| **glTF/GLB** | gltf/Box.glb、gltf/Duck.glb | 1.6 KB / 117.7 KB | Khronos glTF-Sample-Assets | 模型加载 |
| **3D Tiles** | 3dtiles/tileset.json + 2 个 b3dm | 307 KB | CesiumGS/3d-tiles-samples | 3D Tiles 加载（含 2 级 LOD） |
| **DEM** | dem/srtm_tianshan.tif | 436 KB | aliasfox/srtm30m（NASA SRTM 30m） | 地形生成输入 |

另外附带两类**转换产物样本**（由本项目的转换器实际产出）：

| 产物 | 位置 | 说明 |
| --- | --- | --- |
| OSGB 转换的 3D Tiles | 3dtiles/osgb-converted/ | 上表 OSGB 经 3dtile 转换后的真实产物 |
| IFC 转换的 glTF | gltf/from-ifc/ | 上表 4 个 IFC 经 IfcConvert 转换后的真实产物 |

---

## 二、各格式的具体情况

### OSGB（倾斜摄影）

```
osgb/
├── metadata.xml                          # 必需：SRS + SRSOrigin
└── Data/
    └── Tile_000_L16_0/
        └── Tile_000_L16_0.osgb          # 真实倾斜摄影瓦片
```

**为什么是这个目录结构**：3dtile 要求输入是**包含 Data/ 的父目录**，
且 Data/ 下每个 Tile_xxx/ 目录里有同名 .osgb。
metadata.xml 必须放在**根目录**（不是 Data/ 下）。

文件内部是标准的 OSG 结构：PagedLOD → Geode → Geometry + Texture2D（内嵌 JPEG 纹理），
文件头 A1 0E 91 6C 45 45 FB 1A 是 OpenSceneGraph 的固定 magic。

### IFC（BIM）

4 个官方 IFC4 规范模型，覆盖不同构件类型：

| 文件 | 构件 | 转换后 glb |
| --- | --- | --- |
| wall-extruded-solid.ifc | 墙（拉伸实体） | 1.9 KB |
| slab-extruded-solid.ifc | 楼板 | 9.8 KB |
| beam-extruded-solid.ifc | 梁 | 7.5 KB |
| geographic-referencing-utm.ifc | UTM 地理参考 | 2.3 KB |

都是 buildingSMART 官方的规范一致性测试模型，文件小但结构完整合法。
最后那个带 UTM 参考的适合验证坐标处理。

### glTF / GLB

- Box.glb（1.6 KB）——最小合法 glTF，用于快速冒烟；
- Duck.glb（117.7 KB）——带纹理的经典模型，能直观看出渲染效果。

from-ifc/ 下是 4 个 IFC 转换出来的 glb，可与上面原始 glTF 对比。

### 3D Tiles（含 b3dm）

```
3dtiles/
├── tileset.json            # 2 级 LOD 的 tileset
├── dragon_low.b3dm         # 43.9 KB  （远看）
└── dragon_medium.b3dm      # 263.1 KB （近看）
```

Cesium 官方的经典龙模型，保留**两级 LOD**：相机拉远看粗模、拉近看精模，
能验证 LOD 切换是否正常工作。

> 原始样本还有第三级 `dragon_high.b3dm`（4.27 MB），这里**有意剔除**：
> 它单文件就占 4.27 MB，而仓库现有最大的已跟踪文件只有 0.65 MB。
> 为了不让一次测试数据提交就把仓库撑大 6 倍，只保留 low/medium 两级——
> LOD 切换的验证效果不受影响。
> 需要最高精度时从 CesiumGS/3d-tiles-samples 的 1.0/TilesetWithDiscreteLOD 取回即可。

osgb-converted/ 是 OSGB 经本项目转换器产出的嵌套 tileset，
结构为「外层 tileset → Data/Tile_xxx/tileset → b3dm」，与 Cesium 格式一致。

### DEM（地形）

srtm_tianshan.tif：NASA SRTM 30m 数据，取**天山**一带 1 度见方后抽稀到 900x900。

| 项 | 值 |
| --- | --- |
| 高程范围 | 368 m ～ 997 m |
| 起伏 | **629 m**（足够看出山脊与山谷） |
| 坐标系 | WGS84 地理坐标 |
| 格式 | GeoTIFF，DEFLATE 压缩 |

选天山是因为原始图幅覆盖了明显的地形起伏——
早期试过赤道附近的图幅，结果整块都是海面（高程全 0），看不出任何效果。

---

## 三、验证结果

每一份都实际跑过，不是只看文件能不能打开：

| 数据 | 验证方式 | 结果 |
| --- | --- | --- |
| OSGB | 3dtile 实转，产出 tileset.json + b3dm | 通过 |
| OSGB | 平台任务 OSGB_CONVERT | SUCCESS / 100% |
| IFC | IfcConvert 实转，4/4 产出 glb | 通过 |
| IFC | 平台任务 BIM_CONVERT | SUCCESS / 100% |
| 3D Tiles | 平台 TilesetValidator 校验（含引用完整性） | PASSED |
| b3dm | 文件头 magic 校验 | 4/4 均为 b3dm（含 osgb-converted 的 1 个） |
| glTF | 文件头 magic 校验 | 6/6 均为 glTF |
| DEM | gdalinfo 读取 + 统计 | GeoTIFF 900x900，起伏 629m |

---

## 四、怎么用

### 跑 OSGB 转换任务

先把 osgb/ 打包成 zip（根目录要含 metadata.xml 与 Data/），然后提交任务：

```
taskType : OSGB_CONVERT
paramsJson: {"assetPath":"<zip路径>", "layerCode":"osgb-sample",
             "srs":"EPSG:4490", "offset":[0,0,0]}
```

### 跑 BIM 转换任务

```
taskType : BIM_CONVERT
paramsJson: {"assetPath":"<ifc路径>", "layerCode":"bim-sample",
             "anchor":[113.2644, 23.1291, 10, 0]}
```

### 直接加载 3D Tiles

把 3dtiles/ 整个目录拷到 Nginx 的 /data/3dtiles/<layerCode>/，
前端用 Cesium 加载 <layerCode>/tileset.json 即可。

### 跑地形任务

TERRAIN_BUILD 需要 ctb-tile，而它**没有 Windows 预编译版**（C++ 项目）。
Linux 环境可直接用 Docker 镜像 tumgis/ctb-quantized-mesh，或在 Linux 下从源码构建。
本机的实测结果是：缺工具时任务**明确失败并给出安装提示**（错误码 2014），不会静默跳过。

---

## 五、需要注意

1. **OSGB 是单瓦片样本**：3dtile 转换时会去找 LOD 子瓦片 Tile_+000_+000_L16_0.osgb 并报一条
   ERROR，但**主转换仍然成功**（产出 tileset.json + b3dm）。真实业务数据是完整瓦片集，不会有这条报错。
2. **Draco/KTX2 压缩没开**：本机用的是 3dtile v0.4（2021 年），不支持这两个参数。
   新版需要 Rust 工具链自行编译。样本验证时用 --gis.three.enable-draco=false。
3. **DEM 已抽稀**：原始 SRTM 是 3601x3601（30m 分辨率），这里抽到 900x900 控制体积，
   地形轮廓保留完整，但细节精度下降。需要更高精度请用原始图幅。
4. 所有数据均为**公开可再分发**的开源测试数据，无版权问题。