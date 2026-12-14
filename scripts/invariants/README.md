# 不变量套件（invariants）

目标：把「项目声称的质量」变成一条命令能跑、会失败、失败后能定位的机器断言。

```bash
node scripts/invariants/run-all.mjs          # 全量（CI 用）
node scripts/invariants/run-all.mjs --fast   # 秒级子集（提交前）
node scripts/invariants/mutation-runner.mjs --list
node scripts/invariants/mutation-runner.mjs --area gis --jobs 2
```

## 一、变异登记表（mutation/*.json）

每条变异 = 一个 JSON 对象，字段固定：

| 字段 | 必填 | 含义 |
|---|---|---|
| `id` | 是 | 全局唯一，`<area>-<序号>-<短名>`，例：`gis-014-crs-wktsrid` |
| `area` | 是 | `gis` / `emg` / `front` / `build`，决定分组与并行 |
| `file` | 是 | 相对仓库根的被变异文件 |
| `find` | 是 | 字面片段，默认必须**唯一**出现 |
| `replace` | 是 | 替换文本；语义必须等价于「把修复回退掉」 |
| `verify` | 是 | 判定命令；**非零退出 = 变红 = 通过** |
| `group` | 否 | 并行分组键，默认按 verify 里的模块推断；同组串行 |
| `allowMultiple` | 否 | `true` 时替换全部出现位置 |
| `legacy` | 否 | 关联的历史缺陷编号或提交号，便于追溯 |

执行器行为（`mutation-runner.mjs`）：

1. `find` 不存在 / `replace` 无变化 → **变异无效，判失败**（不是跳过）。
2. 应用变异 → 跑 `verify` → 期望非零。零退出 = **未打红，判失败**。
3. 无论成败都还原文件；进程异常退出时通过 exit 钩子还原。
4. 结果写 `target/invariants/mutation-report.json`。

### 写一条合格的变异

- **等价回退**：`replace` 要能编译通过，且语义上是「把当初的修复改回去」。
- **不许改判定口径**：`verify` 只能指向真实测试/守卫命令，禁止 `exit 1`、禁止 `|| true`、
  禁止用 `select-string 包含某字符串` 这类文本断言（项目已被它坑过一次）。
- **优先窄验证**：能用单个测试类就不用整个模块，200 条 × 整模块会跑到天荒地老。
- **打不红就补测试**：变异未打红说明覆盖缺口，去补行为测试；不许换一条更容易的变异凑数。

mvn 调用统一写成（离线、单模块，避免每次全量编译）：

```
mvn -B -q -o -f ruoyi/pom.xml -pl ruoyi-gis test -Dtest=SomeTest
```

## 二、环境台账（env-ledger.json）

默认 `mvn test` 的跳过数必须为 **0**。凡是不能在默认环境跑的用例，走两步：

1. 给测试类打 JUnit `@Tag`：`integration`（需真实后端/数据库）或 `environment`（需原生库/外部工具）；
2. 在 `env-ledger.json` 登记：`test`（Class#method 或 Class 级）、`tag`、`reason`、`repro`（最小复现命令）、`substitute`（已有什么替代证据）。

守卫断言：**被排除的测试集合 == 台账集合**（多一条少一条都红），且默认运行跳过数为 0、
带 profile 运行时这些用例必须真跑且通过。

## 三、文档漂移守卫（checks/docs-drift.mjs）

`scripts/gen-status-doc.py` 重生成后，文档里的数字必须与实跑统计逐项相等。
守卫比对的是「文档写出来的数字」与「现场重新计算出来的数字」，不是文档与文档。

## 四、约定

- 新增测试类放到 `<module>/src/test/java/<pkg>/invariants/`，避免与既有测试文件互相覆盖。
- 任何守卫/脚本改动都要能在 CI（Linux, 无本地工具链）上跑，不得依赖 Windows 绝对路径。
- 本目录下不许出现「临时探测脚本」：一次性脚本用完就删，要留存就写成带断言的不变量检查。
