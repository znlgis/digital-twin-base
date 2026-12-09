#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""项目状态文档生成器（取代手写散文）。

目的：让状态文档不可能撒谎。
所有数字（测试数、提交数、代码行数、插件清单、表数量）全部从真实来源读取。

数据来源：
  - 测试数      : surefire-reports/*.xml（需先跑 mvn test）
  - 提交数/哈希 : git
  - 代码行数    : 遍历源码文件
  - 插件清单    : packages/*/plugin.json
  - 数据表数    : psql / mariadb 查询

用法：python scripts/gen-status-doc.py
"""
import argparse, json, re, subprocess, sys, io
from datetime import datetime
from pathlib import Path

sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding="utf-8")

ROOT = Path(__file__).resolve().parent.parent


def run(cmd, cwd=None):
    """执行命令并返回 stdout（失败返回空串）。"""
    try:
        r = subprocess.run(cmd, cwd=cwd or ROOT, capture_output=True,
                           text=True, encoding="utf-8", errors="replace", timeout=60)
        return r.stdout.strip() if r.returncode == 0 else ""
    except Exception:
        return ""


def count_tests():
    """从 surefire 报告统计测试数、失败数、跳过数。"""
    reports = ROOT / "ruoyi" / "ruoyi-gis" / "target" / "surefire-reports"
    if not reports.exists():
        return None, None, None
    total = fail = skip = 0
    for f in reports.glob("TEST-*.xml"):
        try:
            head = f.read_text(encoding="utf-8", errors="replace")[:2000]
            m = re.search(r'tests="(\d+)"', head)
            n = re.search(r'failures="(\d+)"', head)
            s = re.search(r'skipped="(\d+)"', head)
            e = re.search(r'errors="(\d+)"', head)
            if m:
                total += int(m.group(1))
                fail += int(n.group(1) if n else 0) + int(e.group(1) if e else 0)
                skip += int(s.group(1) if s else 0)
        except Exception:
            continue
    return total, fail, skip


def count_loc(dirs):
    """统计指定目录下的代码行数。"""
    total = files = 0
    for d in dirs:
        p = ROOT / d
        if not p.exists():
            continue
        for f in p.rglob("*"):
            if not f.is_file() or f.suffix not in (".java", ".js", ".vue", ".ts"):
                continue
            if "dist" in f.parts or "node_modules" in f.parts:
                continue
            try:
                total += len(f.read_text(encoding="utf-8", errors="replace").splitlines())
                files += 1
            except Exception:
                continue
    return files, total


def list_plugins():
    """读插件清单。"""
    plugins = []
    pdir = ROOT / "geolibre-plugins" / "packages"
    if pdir.exists():
        for d in sorted(pdir.iterdir()):
            mf = d / "plugin.json"
            if not mf.exists():
                continue
            try:
                m = json.loads(mf.read_text(encoding="utf-8"))
                dist = d / "dist" / "index.js"
                size = dist.stat().st_size if dist.exists() else 0
                plugins.append({"id": m.get("id", d.name), "name": m.get("name", ""),
                                "version": m.get("version", ""), "size": size})
            except Exception:
                continue
    return plugins


def count_tables():
    """统计数据库表数（失败返回 None）。"""
    pg = run(["docker", "exec", "gis-postgis", "psql", "-U", "gis", "-d", "gisbase",
              "-tAc", "SELECT count(*) FROM information_schema.tables "
                      "WHERE table_schema='public' AND (table_name LIKE 'gis_%' "
                      "OR table_name LIKE 'lyr_%')"])
    my = run(["docker", "exec", "gis-mysql", "mariadb", "-uroot", "-proot_dev_pwd", "ry-vue",
              "-e", "SELECT COUNT(*) FROM information_schema.tables "
                    "WHERE table_schema='ry-vue'"])

    def clean(s):
        for line in s.splitlines():
            line = line.strip()
            if line.isdigit():
                return int(line)
        return None
    return clean(pg), clean(my)


def git_info():
    """取 git 信息。"""
    commits = run(["git", "rev-list", "--count", "HEAD"])
    head = run(["git", "rev-parse", "--short", "HEAD"])
    return commits or "?", head or "?"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="docs/项目状态总览.md")
    args = ap.parse_args()

    tests, fails, skips = count_tests()
    be_files, be_loc = count_loc(["ruoyi/ruoyi-gis/src/main/java"])
    bt_files, bt_loc = count_loc(["ruoyi/ruoyi-gis/src/test/java"])
    fe_files, fe_loc = count_loc(["ruoyi-ui/src/api/gis", "ruoyi-ui/src/views/gis",
                                  "ruoyi-ui/src/components/gis", "ruoyi-ui/src/composables"])
    pl_files, pl_loc = count_loc(["geolibre-plugins/packages"])
    plugins = list_plugins()
    pg_tables, my_tables = count_tables()
    commits, head = git_info()
    sql_dir = ROOT / "sql"
    sql_count = len(list(sql_dir.glob("*.sql"))) if sql_dir.exists() else 0
    now = datetime.now().strftime("%Y-%m-%d %H:%M")

    L = []
    L.append("# 数字孪生底座 项目状态总览")
    L.append("")
    L.append("> **本文档由 `scripts/gen-status-doc.py` 自动生成，请勿手工编辑数字。**")
    L.append(">")
    L.append(f"> 生成时间：{now} · 基线：`{head}`")
    L.append(">")
    L.append("> 所有统计数字均从真实来源读取：surefire 报告、git、源码遍历、")
    L.append("> 数据库查询、plugin.json。重新生成即可反映最新状态。")
    L.append("")
    L.append("## 一、自动统计")
    L.append("")
    L.append("| 项 | 数量 | 来源 |")
    L.append("|---|---|---|")
    if tests is not None:
        L.append(f"| 后端测试 | **{tests}** 个（失败 {fails}，跳过 {skips}） | surefire-reports |")
    else:
        L.append("| 后端测试 | 未运行（先跑 mvn test） | — |")
    L.append(f"| Git 提交 | {commits} | git rev-list |")
    L.append(f"| 后端主代码 | {be_files} 文件 / {be_loc:,} 行 | 源码遍历 |")
    L.append(f"| 后端测试代码 | {bt_files} 文件 / {bt_loc:,} 行 | 源码遍历 |")
    L.append(f"| 前端代码 | {fe_files} 文件 / {fe_loc:,} 行 | 源码遍历 |")
    L.append(f"| 插件代码 | {pl_files} 文件 / {pl_loc:,} 行 | 源码遍历 |")
    L.append(f"| SQL 迁移 | {sql_count} 个 | sql/ 目录 |")
    if pg_tables is not None:
        L.append(f"| PostGIS 表 | {pg_tables} 张 | psql 查询 |")
    if my_tables is not None:
        L.append(f"| MariaDB 表 | {my_tables} 张 | mariadb 查询 |")
    L.append(f"| GeoLibre 插件 | {len(plugins)} 个 | plugin.json |")
    L.append("")
    L.append("## 二、插件清单（自动读取）")
    L.append("")
    L.append("| id | 名称 | 版本 | 产物大小 |")
    L.append("|---|---|---|---|")
    for p in plugins:
        L.append(f"| {p['id']} | {p['name']} | {p['version']} | {p['size'] / 1024:.1f} KB |")
    L.append("")

    manual = ROOT / "docs" / "status-manual-section.md"
    if manual.exists():
        L.append(manual.read_text(encoding="utf-8"))
    else:
        L.append("## 三、说明")
        L.append("")
        L.append("（此节由 docs/status-manual-section.md 提供，用于存放判断性结论。）")

    out = ROOT / args.out
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text("\n".join(L), encoding="utf-8")
    print(f"已生成 {args.out}")
    print(f"  测试 {tests} 个 / 提交 {commits} / 插件 {len(plugins)} 个")
    if pg_tables:
        print(f"  PostGIS {pg_tables} 表 / MariaDB {my_tables} 表")
    return 0


if __name__ == "__main__":
    sys.exit(main())