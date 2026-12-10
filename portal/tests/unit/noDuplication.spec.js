import { describe, expect, it } from 'vitest'
import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'

/**
 * 防复制粘贴守卫。
 *
 * 背景：门户最初是从 ruoyi-ui 复制了 MapFrame / LayerTree / BookmarkPanel 三个组件，
 * 复制后立刻开始漂移（LayerTree 320 vs 379 行，MapFrame 196 vs 158 行），
 * 两份实现谁也不知道对方改了什么。重构后门户侧只剩必要的地图集成代码，
 * 逻辑抽到 utils/ 与 composables/ 里并有单测；LayerTree 已整体删除——门户地图页不再
 * 渲染自己的图层树（与 GeoLibre 左侧面板重叠），图层显隐交给 GeoLibre 自带面板。
 *
 * 这条守卫强制三件事，防止回退成复制粘贴：
 *   1. 门户里不允许出现与 ruoyi-ui 内容完全相同的文件（规范化空白后比较）；
 *   2. 镜像组件保持行数预算，避免有人把管理端大文件整段贴回来；
 *   3. 门户内不允许出现两两内容相同的文件（内部复制同样要拆）。
 */

const ROOT = join(process.cwd(), '..')
const PORTAL_SRC = join(process.cwd(), 'src')
const UPSTREAM_SRC = join(ROOT, 'ruoyi-ui', 'src')

/** 递归列出目录下的源文件 */
function listSourceFiles(dir) {
  const out = []
  const walk = (current) => {
    for (const name of readdirSync(current)) {
      const full = join(current, name)
      const stat = statSync(full)
      if (stat.isDirectory()) {
        if (name === 'node_modules' || name === 'dist') continue
        walk(full)
      } else if (/\.(vue|js|ts)$/.test(name)) {
        out.push(full)
      }
    }
  }
  walk(dir)
  return out
}

/** 规范化空白，避免仅缩进不同就判为"不同实现" */
function normalize(text) {
  return text.replace(/\s+/g, ' ').trim()
}

/** 行数 */
function lineCount(file) {
  return readFileSync(file, 'utf8').split('\n').length
}

describe('no-duplication: 门户不允许复制粘贴管理端实现', () => {
  const portalFiles = listSourceFiles(PORTAL_SRC)
  const upstreamFiles = listSourceFiles(UPSTREAM_SRC)

  it('门户源码里至少有一个文件（守卫本身要能工作）', () => {
    expect(portalFiles.length).toBeGreaterThan(20)
  })

  it('没有任何门户文件与 ruoyi-ui 中同名文件内容完全相同', () => {
    const duplicate = []
    for (const portalFile of portalFiles) {
      const name = portalFile.split(/[\\/]/).pop()
      const upstream = upstreamFiles.filter((f) => f.split(/[\\/]/).pop() === name)
      const portalText = normalize(readFileSync(portalFile, 'utf8'))
      for (const up of upstream) {
        if (normalize(readFileSync(up, 'utf8')) === portalText) {
          duplicate.push(relative(ROOT, portalFile) + ' ≡ ' + relative(ROOT, up))
        }
      }
    }
    expect(duplicate, '发现复制粘贴文件：' + duplicate.join('; ')).toEqual([])
  })

  it('门户内部不允许两个文件内容相同', () => {
    const seen = new Map()
    const pairs = []
    for (const file of portalFiles) {
      const key = normalize(readFileSync(file, 'utf8'))
      if (seen.has(key)) {
        pairs.push(relative(ROOT, seen.get(key)) + ' ≡ ' + relative(ROOT, file))
      } else {
        seen.set(key, file)
      }
    }
    expect(pairs, '门户内部重复：' + pairs.join('; ')).toEqual([])
  })

  it('三个镜像组件保持行数预算（防止贴回管理端大文件）', () => {
    const budgets = {
      'src/components/map/MapFrame.vue': 200,
      'src/components/gis/BookmarkPanel.vue': 260,
      // 二三维一体化图层树（勾选/多选/拖拽/批量按钮）比原先的只读勾选树复杂，
      // 预算按实际实现留出余量，防止把管理端的大文件整段贴进来
      'src/components/gis/LayerTree.vue': 300
    }
    for (const [rel, budget] of Object.entries(budgets)) {
      const count = lineCount(join(process.cwd(), rel))
      expect(count, rel + ' 行数 ' + count + ' 超出预算 ' + budget).toBeLessThanOrEqual(budget)
    }
  })

  it('地图通信只有一处实现（utils/geoEmbed.js）', () => {
    // 只匹配真实 import，注释里提到包名不算
    const offenders = portalFiles.filter(
      (f) => !f.endsWith('geoEmbed.js') && /^\s*import[^\n]*@geolibre\/embed/m.test(readFileSync(f, 'utf8'))
    )
    expect(offenders.map((f) => relative(ROOT, f))).toEqual([])
  })
})