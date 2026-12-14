#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""项目状态文档生成器：所有数字从真实来源现场读取，不手写、不估算。

数据来源（每一项都可在 docs-drift.mjs 里用同一口径复算，两边必须相等）：

  - 后端测试数  : 优先读 target/invariants/backend-tests.json（run-all 在干净全量
                  跑完后落盘的汇总），没有标记才退回 ruoyi/*/target/surefire-reports
                  递归汇总；若磁盘报告 failures>0 或 errors>0，视为变异残留并拒绝生成
                  （不是只看 ruoyi-gis —— 历史上这里漏掉 emg/admin/spi 模块，
                   文档写 179 而实际 485，是本次修复的直接动因）
  - 接口授权矩阵: gis 的 EndpointAuthorizationMatrixTest + emg 的 EmgEndpointAuthorizationMatrixTest 的 @Test 个数
  - 提交数      : git rev-list --count <基线提交>
  - 代码行数    : 遍历源码，排除 target / dist / node_modules / build-cache / coverage
  - SQL 迁移    : sql/**/[VE]*.sql 递归（平台 V* + 业务 E*）
  - 插件清单    : geolibre-plugins/packages/*/plugin.json
  - 数据表数    : docker exec gis-postgis / gis-mysql 查询（不可用则写「未采集」）
  - 前端测试    : portal / geolibre-plugins 现场跑 vitest；门户 E2E 跑 playwright --list

生成两份文件：
  1. docs/项目状态总览.md  —— 整篇生成（末尾拼接 docs/status-manual-section.md 的人工结论）
  2. README.md             —— 只替换 <!-- AUTO-STATS:BEGIN --> 与 <!-- AUTO-STATS:END --> 之间的表格

python 命令说明（本机实测）：`python` = C:/OSGeo4W/bin/python.exe（3.12.16）可用；
`py` 启动器不存在。CI 上一般是 `python3`。

用法：

    python scripts/gen-status-doc.py
    python scripts/gen-status-doc.py --check   # 只比对不写文件，漂移退出 1

注意：本脚本不是守卫。守卫是 node scripts/invariants/checks/docs-drift.mjs（只用 node，
CI 不保证有 python）。两者口径必须一致，改动数字来源时两边同步。
"""
import argparse
import json
import re
import shutil
import subprocess
import sys
from datetime import datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

# 遍历源码时跳过的构建产物目录（GeoLibre 源码解包在 build-cache 里，必须排除）
SKIP_DIRS = {"target", "dist", "node_modules", "build-cache", "coverage", ".git"}
CODE_EXTS = {".java", ".js", ".vue", ".ts"}

BACKEND_MODULES = ["ruoyi-admin", "ruoyi-common", "ruoyi-emg", "ruoyi-framework",
                   "ruoyi-generator", "ruoyi-gis", "ruoyi-gis-spi", "ruoyi-quartz", "ruoyi-system"]


def run(cmd, cwd=None, timeout=300):
    """执行命令并返回 (exitcode, stdout)；进程起不来时返回 (None, "")。"""
    try:
        r = subprocess.run(cmd, cwd=str(cwd or ROOT), capture_output=True, text=True,
                           encoding="utf-8", errors="replace", timeout=timeout)
        return r.returncode, (r.stdout or "")
    except Exception:
        return None, ""


def walk_code(rel_dir):
    """递归收集源码文件，跳过构建产物目录。"""
    base = ROOT / rel_dir
    if not base.is_dir():
        return []
    out = []
    for f in base.rglob("*"):
        if not f.is_file() or f.suffix not in CODE_EXTS:
            continue
        if any(part in SKIP_DIRS for part in f.relative_to(ROOT).parts):
            continue
        out.append(f)
    return out


def count_lines(path):
    """按换行符数行（与 docs-drift.mjs 的字节口径完全一致）。"""
    data = path.read_bytes()
    if not data:
        return 0
    n = data.count(b"\n")
    if not data.endswith(b"\n"):
        n += 1
    return n


def count_loc(rel_dirs):
    files = []
    for d in rel_dirs:
        files.extend(walk_code(d))
    return len(files), sum(count_lines(f) for f in files)


CLEAN_MARKER = "target/invariants/backend-tests.json"


def read_clean_marker():
    """读 run-all 在干净全量跑后落盘的汇总；不存在或不可解析返回 None。"""
    p = ROOT / CLEAN_MARKER
    if not p.exists():
        return None
    try:
        m = json.loads(p.read_text(encoding="utf-8"))
    except Exception:
        return None
    if not isinstance(m, dict) or "tests" not in m:
        return None
    return {
        "source": "marker",
        "tests": int(m.get("tests", 0)),
        "failures": int(m.get("failures", 0)),
        "errors": int(m.get("errors", 0)),
        "skipped": int(m.get("skipped", 0)),
        "module_count": int(m.get("modules", 0)),
        "reports": int(m.get("xmls", 0)),
        "sampled_at": m.get("generatedAt", ""),
        "commit": m.get("commit", ""),
        "polluted": False,
    }


def disk_surefire():
    """递归汇总所有模块磁盘上的 surefire 报告。"""
    dirs = sorted(p for p in (ROOT / "ruoyi").rglob("surefire-reports") if p.is_dir())
    total = failures = errors = skipped = 0
    modules = []
    latest = 0.0
    attr_re = re.compile(r'\b(tests|failures|errors|skipped)="(\d+)"')
    for d in dirs:
        xmls = sorted(d.glob("TEST-*.xml"))
        if not xmls:
            continue
        mt = mf = me = ms = 0
        for f in xmls:
            latest = max(latest, f.stat().st_mtime)
            head = f.read_text(encoding="utf-8", errors="replace")
            m = re.search(r"<testsuite\b[^>]*>", head)
            if not m:
                continue
            attrs = dict(attr_re.findall(m.group(0)))
            mt += int(attrs.get("tests", 0))
            mf += int(attrs.get("failures", 0))
            me += int(attrs.get("errors", 0))
            ms += int(attrs.get("skipped", 0))
        modules.append({"module": d.parent.parent.name, "tests": mt, "failures": mf,
                        "errors": me, "skipped": ms, "reports": len(xmls)})
        total += mt
        failures += mf
        errors += me
        skipped += ms
    if not modules:
        return None
    return {
        "source": "surefire",
        "tests": total, "failures": failures, "errors": errors, "skipped": skipped,
        "module_count": len(modules),
        "reports": sum(m["reports"] for m in modules),
        "sampled_at": datetime.fromtimestamp(latest).strftime("%Y-%m-%d %H:%M:%S"),
        "commit": "",
        "polluted": failures > 0 or errors > 0,
    }


def backend_tests():
    """后端测试汇总：干净标记优先；磁盘报告疑似变异残留时拒绝使用。

    返回 (stats, discarded)：
      stats     = 可写入文档的汇总，或 None（没有干净数据）
      discarded = 被丢弃的磁盘集（用于在文档/终端说明为什么没数字）
    """
    marker = read_clean_marker()
    disk = disk_surefire()
    if marker is not None and marker["failures"] == 0 and marker["errors"] == 0:
        return marker, disk
    if disk is not None and disk["polluted"]:
        return None, disk
    if disk is not None:
        return disk, None
    return None, None


AUTHZ_MATRICES = [
    ("gis", "ruoyi/ruoyi-gis/src/test/java/com/ruoyi/gis/security/EndpointAuthorizationMatrixTest.java"),
    ("emg", "ruoyi/ruoyi-emg/src/test/java/com/ruoyi/emg/security/EmgEndpointAuthorizationMatrixTest.java"),
]


def count_authz_matrix_tests():
    """两块接口授权矩阵测试各自的 @Test 数（gis + emg）；都找不到返回 None。

    口径 = 测试方法数（@Test），不是端点个数：端点基线冻结在测试类内部。
    """
    counts = {}
    for key, rel in AUTHZ_MATRICES:
        p = ROOT / rel
        counts[key] = (len(re.findall(r"^\s*@Test\b", p.read_text(encoding="utf-8", errors="replace"), re.M))
                       if p.exists() else 0)
    if not any(counts.values()):
        return None
    return {"total": counts["gis"] + counts["emg"], "gis": counts["gis"], "emg": counts["emg"]}


def count_offline_guard_checks():
    for rel in ("scripts/checks/offline-guard.mjs", "scripts/offline-guard.mjs"):
        p = ROOT / rel
        if p.exists():
            return len(re.findall(r"^check\(", p.read_text(encoding="utf-8", errors="replace"), re.M))
    return None


def count_ci_jobs():
    p = ROOT / ".github/workflows/ci.yml"
    if not p.exists():
        return None
    lines = p.read_text(encoding="utf-8", errors="replace").splitlines()
    in_jobs = False
    jobs = 0
    for line in lines:
        if not in_jobs:
            if re.match(r"^jobs:\s*$", line):
                in_jobs = True
            continue
        if re.match(r"^\s{2}[A-Za-z0-9_-]+:\s*$", line):
            jobs += 1
        elif line.strip() and not line.startswith("  "):
            break
    return jobs


def list_plugins():
    pdir = ROOT / "geolibre-plugins" / "packages"
    plugins = []
    if not pdir.is_dir():
        return plugins
    for d in sorted(pdir.iterdir()):
        mf = d / "plugin.json"
        if not d.is_dir() or not mf.exists():
            continue
        try:
            m = json.loads(mf.read_text(encoding="utf-8"))
        except Exception:
            continue
        dist = d / "dist" / "index.js"
        plugins.append({
            "id": m.get("id", d.name),
            "name": m.get("name", ""),
            "version": m.get("version", ""),
            "bytes": dist.stat().st_size if dist.exists() else 0,
            "kind": "platform" if d.name.startswith("geolibre-") else (
                "business" if d.name.startswith("emg-") else "unknown"),
        })
    return plugins


def sql_migrations():
    base = ROOT / "sql"
    if not base.is_dir():
        return None
    files = [f for f in base.rglob("*.sql") if re.match(r"^[VE]", f.name)]
    platform = [f for f in files if "emg" not in f.relative_to(base).parts]
    business = [f for f in files if "emg" in f.relative_to(base).parts]
    return {"total": len(files), "platform": len(platform), "business": len(business)}


def git_info():
    _, count = run(["git", "rev-list", "--count", "HEAD"])
    count = count.strip()
    _, head = run(["git", "rev-parse", "--short", "HEAD"])
    _, shallow = run(["git", "rev-parse", "--is-shallow-repository"])
    full_history = shallow.strip() != "true"
    return (count if count.isdigit() else None), (head.strip() or "?"), full_history


def db_counts():
    """查数据库表数；不可用返回 None。口径与 docs-drift.mjs 一致。"""
    pg = run(["docker", "exec", "gis-postgis", "psql", "-U", "gis", "-d", "gisbase", "-tAc",
              "SELECT count(*) FROM information_schema.tables WHERE table_schema='public' "
              "AND table_name LIKE 'gis_%'"], timeout=60)
    my = run(["docker", "exec", "gis-mysql", "mariadb", "-uroot", "-proot_dev_pwd", "ry-vue",
              "-N", "-e",
              "SELECT count(*) FROM information_schema.tables WHERE table_schema='ry-vue'"], timeout=60)
    my_sys = run(["docker", "exec", "gis-mysql", "mariadb", "-uroot", "-proot_dev_pwd", "ry-vue",
                  "-N", "-e",
                  "SELECT count(*) FROM information_schema.tables WHERE table_schema='ry-vue' "
                  "AND table_name LIKE 'sys_%'"], timeout=60)

    def num(res):
        code, out = res
        if code != 0:
            return None
        for line in out.splitlines():
            line = line.strip()
            if line.isdigit():
                return int(line)
        return None

    pg_n, my_n, sys_n = num(pg), num(my), num(my_sys)
    if pg_n is None and my_n is None:
        return None
    return {"postgis": pg_n, "mariadb": my_n, "sys": sys_n}


def node_bin():
    """前端测试必须用 node 跑（不是 python）。找不到返回 None。"""
    return shutil.which("node") or shutil.which("node.exe")


def frontend_tests():
    """现场跑前端测试；依赖缺失时返回带 error 的项（文档写「未运行」并给原因）。"""
    res = {}
    node = node_bin()
    if not node:
        return {key: {"error": "未找到 node，可执行前端测试"} for key in ("portal", "plugins", "e2e")}
    for key, cwd, rel in (
        ("portal", "portal", "node_modules/vitest/vitest.mjs"),
        ("plugins", "geolibre-plugins", "node_modules/vitest/vitest.mjs"),
    ):
        vitest = ROOT / cwd / rel
        if not vitest.exists():
            res[key] = {"error": "依赖未安装：cd %s && npm ci / pnpm install" % cwd}
            continue
        out_json = ROOT / "target" / ("status-%s-vitest.json" % key)
        out_json.parent.mkdir(parents=True, exist_ok=True)
        code, _ = run([node, str(vitest), "run", "--reporter=json",
                       "--outputFile=" + str(out_json)], cwd=ROOT / cwd, timeout=300)
        if not out_json.exists():
            res[key] = {"error": "vitest 未产出 JSON 报告（退出码 %s）" % code}
            continue
        try:
            j = json.loads(out_json.read_text(encoding="utf-8"))
        except Exception:
            res[key] = {"error": "vitest JSON 报告解析失败"}
            continue
        res[key] = {
            "total": int(j.get("numTotalTests", 0)),
            "failed": int(j.get("numFailedTests", 0)),
            "files": len(j.get("testResults", [])),
            "exit": code,
        }
    e2e_cli = ROOT / "portal" / "node_modules" / "@playwright" / "test" / "cli.js"
    if not e2e_cli.exists():
        res["e2e"] = {"error": "依赖未安装：cd portal && npm ci"}
    else:
        code, out = run([node, str(e2e_cli), "test", "--list"], cwd=ROOT / "portal", timeout=300)
        m = re.search(r"Total:\s*(\d+)\s+tests?\s+in\s+(\d+)\s+files?", out)
        res["e2e"] = {"total": int(m.group(1)), "files": int(m.group(2)), "exit": code} if m else {
            "error": "playwright --list 输出无法解析（退出码 %s）" % code}
    return res


def fmt_kb(n):
    tenths = int((n * 10) / 1024 + 0.5)
    return "%.1f KB" % (tenths / 10)


def build_stats():
    stats = {}
    stats["tests"], stats["tests_discarded"] = backend_tests()
    stats["loc_backend_main"] = count_loc(["ruoyi/%s/src/main/java" % m for m in BACKEND_MODULES])
    stats["loc_backend_test"] = count_loc(["ruoyi/%s/src/test/java" % m for m in BACKEND_MODULES])
    stats["loc_ruoyi_ui"] = count_loc(["ruoyi-ui/src"])
    stats["loc_portal"] = count_loc(["portal/src"])
    stats["loc_plugins"] = count_loc([str(p) for p in
                                      sorted((ROOT / "geolibre-plugins" / "packages").glob("*/src"))])
    stats["plugins"] = list_plugins()
    stats["sql"] = sql_migrations()
    commits, head, full_history = git_info()
    stats["git"] = {"commits": commits, "head": head, "full": full_history}
    stats["db"] = db_counts()
    stats["frontend"] = frontend_tests()
    stats["authz"] = count_authz_matrix_tests()
    stats["offline_guard"] = count_offline_guard_checks()
    stats["ci_jobs"] = count_ci_jobs()
    return stats


def fmt_files_lines(fl):
    files, lines = fl
    return "%s 文件 / %s 行" % (format(files, ","), format(lines, ","))


def surefire_cell(t, discarded=None):
    if t is None:
        if discarded is not None:
            return "未运行（磁盘 surefire 报告 failures=%d / errors=%d，疑似变异残留，拒绝采用）" % (
                discarded["failures"], discarded["errors"])
        return "未运行（先跑 mvn test 或 node scripts/invariants/run-all.mjs）"
    return "**%d** 个（失败 %d，错误 %d，跳过 %d）" % (t["tests"], t["failures"], t["errors"], t["skipped"])


def frontend_cell(fe, key):
    d = fe.get(key) or {}
    if d.get("error"):
        return "未运行（%s）" % d["error"]
    return "**%d** 个（%d 个文件，失败 %d）" % (d["total"], d["files"], d["failed"])


def e2e_cell(fe):
    d = fe.get("e2e") or {}
    if d.get("error"):
        return "未运行（%s）" % d["error"]
    return "%d 个用例（%d 个 spec 文件）" % (d["total"], d["files"])


def authz_cell(a):
    if a is None:
        return "未找到测试类"
    return "%d 项（gis %d / emg %d）" % (a["total"], a["gis"], a["emg"])


def sql_cell(s):
    if s is None:
        return "未采集"
    return "%d 个（平台 %d / 业务 %d）" % (s["total"], s["platform"], s["business"])


def db_cell(db, key):
    if db is None or db.get(key) is None:
        return "未采集（docker/数据库不可用）"
    return "%d 张" % db[key]


def plugin_counts(plugins):
    platform = sum(1 for p in plugins if p["kind"] == "platform")
    business = sum(1 for p in plugins if p["kind"] == "business")
    return len(plugins), platform, business


def tests_source_cell(t):
    """来源单元格：干净标记与磁盘报告的模块/XML 数口径一致（run-all 同样按目录计数）。"""
    if not t:
        return "`target/invariants/backend-tests.json` 或 `ruoyi/*/target/surefire-reports`"
    origin = ("`target/invariants/backend-tests.json`（run-all 干净全量跑落盘）"
              if t["source"] == "marker" else "`ruoyi/*/target/surefire-reports`")
    return "%s（%d 模块 / %d 个 XML）" % (origin, t["module_count"], t["reports"])


def render_stats_rows(stats):
    t = stats["tests"]
    n_plugins, n_platform, n_business = plugin_counts(stats["plugins"])
    rows = []
    rows.append(("后端测试", surefire_cell(t, stats.get("tests_discarded")), tests_source_cell(t)))
    rows.append(("接口授权矩阵", authz_cell(stats["authz"]),
                 "`EndpointAuthorizationMatrixTest` + `EmgEndpointAuthorizationMatrixTest` 的 `@Test`"))
    rows.append(("Git 提交", str(stats["git"]["commits"]) if stats["git"]["commits"] else "未知",
                 "`git rev-list --count HEAD`（基线 `%s`）" % stats["git"]["head"]))
    rows.append(("后端主代码", fmt_files_lines(stats["loc_backend_main"]),
                 "`ruoyi/*/src/main/java`（含 vendored，排除 target）"))
    rows.append(("后端测试代码", fmt_files_lines(stats["loc_backend_test"]),
                 "`ruoyi/*/src/test/java`（排除 target）"))
    rows.append(("管理端前端代码", fmt_files_lines(stats["loc_ruoyi_ui"]),
                 "`ruoyi-ui/src`（排除 node_modules/dist）"))
    rows.append(("门户前端代码", fmt_files_lines(stats["loc_portal"]),
                 "`portal/src`（排除 node_modules/dist）"))
    rows.append(("插件代码", fmt_files_lines(stats["loc_plugins"]),
                 "`geolibre-plugins/packages/*/src`（排除 dist）"))
    rows.append(("SQL 迁移", sql_cell(stats["sql"]), "`sql/**/[VE]*.sql` 递归"))
    rows.append(("PostGIS 业务表", db_cell(stats["db"], "postgis"),
                 "psql `information_schema`（`gis_*`；`lyr_*` 为运行时数据表，不计）"))
    rows.append(("MariaDB 表", db_cell(stats["db"], "mariadb"),
                 "mariadb `information_schema`（含 `sys_*` / `qrtz_*` / `gen_*`）"))
    rows.append(("GeoLibre 插件", "%d 个（平台 %d / 业务 %d）" % (n_plugins, n_platform, n_business),
                 "`geolibre-plugins/packages/*/plugin.json`"))
    return rows


def render_table(rows, header):
    out = ["| %s | %s | %s |" % header, "|---|---|---|"]
    for a, b, c in rows:
        out.append("| %s | %s | %s |" % (a, b, c))
    return out


def render_readme_block(stats):
    t = stats["tests"]
    fe = stats["frontend"]
    rows = [
        ("后端测试", surefire_cell(t, stats.get("tests_discarded")), tests_source_cell(t)),
        ("接口授权矩阵", authz_cell(stats["authz"]),
         "`EndpointAuthorizationMatrixTest` + `EmgEndpointAuthorizationMatrixTest` 的 `@Test`"),
        ("门户单元测试", frontend_cell(fe, "portal"), "`portal` · vitest 实跑"),
        ("插件契约测试", frontend_cell(fe, "plugins"), "`geolibre-plugins` · vitest 实跑"),
        ("门户 E2E", e2e_cell(fe), "`portal/e2e` · `playwright test --list`"),
        ("离线化静态守卫", ("%d 项" % stats["offline_guard"]) if stats["offline_guard"] is not None else "未找到脚本",
         "`scripts/checks/offline-guard.mjs`（进不变量套件）"),
        ("CI job", ("%d 个" % stats["ci_jobs"]) if stats["ci_jobs"] is not None else "未找到工作流",
         "`.github/workflows/ci.yml`"),
    ]
    return render_table(rows, ("项", "实测", "来源"))


def render_status_doc(stats, now):
    t = stats["tests"]
    L = []
    L.append("# 数字孪生底座 项目状态总览")
    L.append("")
    L.append("> **本文档由 `scripts/gen-status-doc.py` 自动生成，请勿手工编辑数字。**")
    L.append(">")
    L.append("> 生成时间：%s · 基线：`%s`" % (now, stats["git"]["head"]))
    L.append(">")
    L.append("> 所有统计数字均从真实来源读取：后端测试汇总（优先 run-all 干净标记，其次 surefire）、")
    L.append("> git、源码遍历、数据库查询、plugin.json、vitest/playwright 实跑。")
    if t:
        L.append(">")
        origin = ("run-all 干净全量跑落盘（%s）" % t["sampled_at"] if t["source"] == "marker"
                  else "磁盘 surefire 报告（最新 %s）" % t["sampled_at"])
        L.append("> 后端测试来源：%s，%d 个模块 / %d 个 XML。" % (origin, t["module_count"], t["reports"]))
    elif stats.get("tests_discarded"):
        d = stats["tests_discarded"]
        L.append(">")
        L.append("> **后端测试未采用**：磁盘 surefire 报告 failures=%d / errors=%d，疑似变异运行残留；"
                 "先跑一次干净的全量 mvn test，或 node scripts/invariants/run-all.mjs。" % (
                     d["failures"], d["errors"]))
    L.append(">")
    L.append("> 改代码或测试后运行 `python scripts/gen-status-doc.py` 重生成；")
    L.append("> `node scripts/invariants/checks/docs-drift.mjs` 会现场重算同一批数字，不一致即失败。")
    L.append("")
    L.append("## 一、自动统计")
    L.append("")
    L.extend(render_table(render_stats_rows(stats), ("项", "数量", "来源")))
    L.append("")
    L.append("## 二、插件清单（自动读取）")
    L.append("")
    L.append("| id | 名称 | 版本 | 产物大小 |")
    L.append("|---|---|---|---|")
    for p in stats["plugins"]:
        L.append("| %s | %s | %s | %s |" % (p["id"], p["name"], p["version"], fmt_kb(p["bytes"])))
    L.append("")
    manual = ROOT / "docs" / "status-manual-section.md"
    if manual.exists():
        L.append(manual.read_text(encoding="utf-8").rstrip())
    else:
        L.append("## 三、说明")
        L.append("")
        L.append("（此节由 docs/status-manual-section.md 提供，用于存放判断性结论。）")
    L.append("")
    return "\n".join(L)


README_BEGIN = "<!-- AUTO-STATS:BEGIN 由 scripts/gen-status-doc.py 生成，勿手改 -->"
README_END = "<!-- AUTO-STATS:END -->"


def replace_readme_block(text, block_lines):
    start = text.find(README_BEGIN)
    end = text.find(README_END)
    if start < 0 or end < 0 or end < start:
        raise SystemExit("README.md 缺少 AUTO-STATS 标记，拒绝写入（先恢复标记再重生成）")
    head = text[: start + len(README_BEGIN)]
    tail = text[end:]
    return head + "\n" + "\n".join(block_lines) + "\n" + tail


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--check", action="store_true", help="只比对不写文件")
    args = ap.parse_args()

    stats = build_stats()
    now = datetime.now().strftime("%Y-%m-%d %H:%M")
    status_text = render_status_doc(stats, now)

    readme_path = ROOT / "README.md"
    readme_old = readme_path.read_text(encoding="utf-8")
    readme_new = replace_readme_block(readme_old, render_readme_block(stats))

    status_path = ROOT / "docs" / "项目状态总览.md"
    status_old = status_path.read_text(encoding="utf-8") if status_path.exists() else ""

    if args.check:
        drift = []
        if status_old != status_text:
            drift.append("docs/项目状态总览.md 与现场统计不一致")
        if readme_old != readme_new:
            drift.append("README.md 的 AUTO-STATS 块与现场统计不一致")
        if drift:
            print("文档漂移：")
            for d in drift:
                print("  - " + d)
            return 1
        print("文档与现场统计一致。")
        return 0

    status_path.parent.mkdir(parents=True, exist_ok=True)
    status_path.write_text(status_text, encoding="utf-8")
    readme_path.write_text(readme_new, encoding="utf-8")
    t = stats["tests"]
    fe = stats["frontend"]
    print("已生成 docs/项目状态总览.md 与 README.md（AUTO-STATS 块）")
    print("  后端测试 %s" % (("%d（失败 %d / 跳过 %d，来源 %s）" % (t["tests"], t["failures"], t["skipped"],
                                                               t["source"])) if t else "未采用（疑似变异残留或无报告）"))
    print("  Git 提交 %s @ %s" % (stats["git"]["commits"], stats["git"]["head"]))
    print("  SQL 迁移 %s / 插件 %d" % (stats["sql"]["total"] if stats["sql"] else "?",
                                     len(stats["plugins"])))
    for key in ("portal", "plugins", "e2e"):
        d = fe.get(key) or {}
        print("  前端 %-8s %s" % (key, d.get("error") or d.get("total")))
    return 0


if __name__ == "__main__":
    sys.exit(main())
