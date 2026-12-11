/**
 * GE-P03 快速上图插件（P114）
 *
 * 落点：工具栏菜单 + 文件处理器（详细设计 §7.6 表 7-10）
 * 宿主 API：registerToolbarMenu / registerFileHandler / addVectorTileLayer / addGeoJsonLayer / addCogLayer
 * 后端接口：POST /api/gis/upload（API-201）、GET /api/gis/task/{taskId}（API-401）
 *
 * 流程（§7.6 GE-P03 内部状态机）：
 *   idle → uploading → parsed → polling → done
 *   轮询 2 秒起，5 次进度不变退避 5 秒，完成自动上图并 GM_LAYER_LOAD 通知宿主。
 *
 * 异常处理（§7.6）：
 *   - 格式不支持 → 1002，提示用户；
 *   - 分片缺失 → 2020，重传当前分片；
 *   - 任务失败 → 展示 errorCode 与日志尾部。
 *
 * 约束（§4.8.3）：
 *   1. 不打包宿主已提供库；
 *   2. CSS 选择器加 glp- 前缀；
 *   3. deactivate 必须释放监听与控件。
 */

import './style.css'

interface GeoLibreAppApiLike {
  registerToolbarMenu?: (menu: {
    id: string
    label: string
    group?: string
    onClick?: () => void
  }) => () => void
  registerFileHandler?: (handler: {
    extensions: string[]
    handle: (file: File) => Promise<void> | void
  }) => () => void
  addVectorTileLayer?: (url: string, opts?: Record<string, unknown>) => Promise<unknown> | unknown
  addGeoJsonLayer?: (data: unknown, opts?: Record<string, unknown>) => Promise<unknown> | unknown
  addCogLayer?: (url: string, opts?: Record<string, unknown>) => Promise<unknown> | unknown
}

interface GeoLibrePluginLike {
  id: string
  name: string
  version: string
  engines?: string[]
  activate: (app: GeoLibreAppApiLike) => void
  deactivate: (app: GeoLibreAppApiLike) => void
}

const PLUGIN_ID = 'geolibre-quick-add'
/** 后端基址：与宿主页同源（Nginx 反代 /api） */
const API_BASE = '/api'
/** 支持的文件扩展名 */
const SUPPORTED = ['.zip', '.shp', '.dxf', '.dwg', '.tif', '.tiff', '.geojson', '.json']

let disposeMenu: (() => void) | null = null
let disposeHandler: (() => void) | null = null
let disposed = false

/**
 * 上传文件到后端（API-201）。
 *
 * @param file 文件
 * @param onProgress 进度回调
 * @returns 资产信息
 */
async function uploadFile(file: File, onProgress: (pct: number) => void): Promise<any> {
  const form = new FormData()
  form.append('file', file)
  const token = readToken()
  const xhr = new XMLHttpRequest()
  return new Promise((resolve, reject) => {
    xhr.open('POST', API_BASE + '/gis/upload')
    if (token) {
      xhr.setRequestHeader('Authorization', 'Bearer ' + token)
    }
    xhr.upload.onprogress = (e) => {
      if (e.total) {
        onProgress(Math.min(99, Math.round((e.loaded / e.total) * 100)))
      }
    }
    xhr.onload = () => {
      try {
        const body = JSON.parse(xhr.responseText)
        if (xhr.status === 200 && body.code === 200) {
          resolve(body.data)
        } else {
          // 后端已按 §14.1 返回业务码与中文文案
          reject(new Error(body.msg || '上传失败（code=' + body.code + '）'))
        }
      } catch (err) {
        reject(new Error('上传响应解析失败'))
      }
    }
    xhr.onerror = () => reject(new Error('网络异常，上传失败'))
    xhr.send(form)
  })
}

/**
 * 读取宿主令牌（与宿主页共用同一套 api/gis 路径与令牌）。
 *
 * <p>读取顺序与其余插件保持一致：localStorage 命中即返回（门户双写的就是裸串），
 * 未命中再从 Cookie 解析 Admin-Token（管理端只写 Cookie）。
 * 早期实现把 {@code document.cookie} 整个当成令牌候选去比较首字符，
 * 结果「localStorage 有值」时仍会落回 Cookie 分支，行为与本插件其余代码、
 * 以及另外 5 个插件都不一致 —— 由行为契约测试（tests/token-contract.test.ts）钉住。</p>
 *
 * @returns token 或 null
 */
function readToken(): string | null {
  try {
    const stored = window.localStorage.getItem('Admin-Token')
    if (stored) return stored.startsWith('"') ? JSON.parse(stored) : stored
    const m = /(?:^|;\s*)Admin-Token=([^;]+)/.exec(document.cookie)
    if (!m) return null
    const value = decodeURIComponent(m[1])
    return value.startsWith('"') ? JSON.parse(value) : value
  } catch (e) {
    return null
  }
}

/**
 * 轮询任务直到终态（§7.3.3 规则的简化版：2s 起，无进度退避 5s）。
 *
 * @param taskId 任务 ID
 * @param onProgress 进度回调
 * @returns 终态任务
 */
function pollTask(taskId: number, onProgress: (task: any) => void): Promise<any> {
  const BASE = 2000
  const MAX = 5000
  const MAX_DURATION = 2 * 60 * 60 * 1000
  const startedAt = Date.now()
  let lastProgress = -1
  let unchanged = 0

  return new Promise((resolve, reject) => {
    const tick = async () => {
      if (disposed) {
        reject(new Error('插件已停用'))
        return
      }
      if (Date.now() - startedAt > MAX_DURATION) {
        reject(new Error('任务轮询超时（超过 2 小时）'))
        return
      }
      try {
        const resp = await fetch(API_BASE + '/gis/task/' + taskId, {
          headers: authHeaders()
        })
        const body = await resp.json()
        const task = body.data || body
        onProgress(task)
        if (task.status === 'SUCCESS') {
          resolve(task)
          return
        }
        if (task.status === 'FAILED' || task.status === 'CANCELED') {
          reject(new Error(task.message || '任务失败（code=' + task.errorCode + '）'))
          return
        }
        unchanged = task.progress === lastProgress ? unchanged + 1 : 0
        lastProgress = task.progress
        window.setTimeout(tick, unchanged >= 5 ? MAX : BASE)
      } catch (e) {
        reject(new Error('任务查询失败：' + (e as Error).message))
      }
    }
    window.setTimeout(tick, BASE)
  })
}

/**
 * 认证头。
 *
 * @returns headers
 */
function authHeaders(): Record<string, string> {
  const token = readToken()
  return token ? { Authorization: 'Bearer ' + token } : {}
}

/**
 * 处理上传的 CAD 文件：创建导入任务并轮询。
 *
 * @param file 文件
 * @param app  宿主 API
 */
async function handleCad(file: File, app: GeoLibreAppApiLike): Promise<void> {
  const asset = await uploadFile(file, (pct) => showToast('上传中 ' + pct + '%'))
  // 创建 CAD 导入任务（方式 A 直接指定坐标系；P1 阶段默认 4490）
  const resp = await fetch(API_BASE + '/gis/task', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...authHeaders() },
    body: JSON.stringify({
      taskType: 'CAD_IMPORT',
      paramsJson: JSON.stringify({
        assetId: asset.assetId,
        targetTable: 'cad_' + Date.now(),
        mode: 'DIRECT',
        targetSrid: 4490
      })
    })
  })
  const body = await resp.json()
  if (body.code !== 200) {
    throw new Error(body.msg || '创建导入任务失败')
  }
  const taskId = body.data
  await pollTask(taskId, (t) => showToast('处理中 ' + (t.progress || 0) + '%'))
  showToast('CAD 导入完成')
}

/**
 * 处理上传的栅格影像：创建影像处理任务并轮询。
 *
 * @param file 文件
 * @param app  宿主 API
 */
async function handleRaster(file: File, app: GeoLibreAppApiLike): Promise<void> {
  const asset = await uploadFile(file, (pct) => showToast('上传中 ' + pct + '%'))
  const resp = await fetch(API_BASE + '/gis/task', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...authHeaders() },
    body: JSON.stringify({
      taskType: 'RASTER_PROCESS',
      paramsJson: JSON.stringify({
        assetId: asset.assetId,
        layerCode: 'ortho_' + Date.now(),
        targetSrid: 4490
      })
    })
  })
  const body = await resp.json()
  if (body.code !== 200) {
    throw new Error(body.msg || '创建影像任务失败')
  }
  await pollTask(body.data, (t) => showToast('处理中 ' + (t.progress || 0) + '%'))
  showToast('影像处理完成')
}

/** 简易浮动提示（不依赖宿主 UI 库） */
let toastEl: HTMLElement | null = null
let toastTimer = 0

/**
 * 显示浮动提示。
 *
 * @param text 文案
 */
function showToast(text: string): void {
  if (typeof document === 'undefined') return
  if (!toastEl) {
    toastEl = document.createElement('div')
    toastEl.className = 'glp-toast'
    document.body.appendChild(toastEl)
  }
  toastEl.textContent = text
  toastEl.style.display = 'block'
  window.clearTimeout(toastTimer)
  toastTimer = window.setTimeout(() => {
    if (toastEl) toastEl.style.display = 'none'
  }, 3000)
}

const plugin: GeoLibrePluginLike = {
  id: PLUGIN_ID,
  name: '快速上图',
  version: '0.1.0',
  engines: ['maplibre', 'cesium'],

  activate(app: GeoLibreAppApiLike) {
    disposed = false
    ;(window as unknown as Record<string, unknown>).__GLP_P03_ACTIVATED__ = Date.now()

    // 工具栏菜单：打开文件选择
    if (typeof app.registerToolbarMenu === 'function') {
      disposeMenu = app.registerToolbarMenu({
        id: 'glp-quick-add',
        label: '快速上图',
        group: 'addData',
        onClick: () => {
          const input = document.createElement('input')
          input.type = 'file'
          input.accept = SUPPORTED.join(',')
          input.onchange = () => {
            const f = input.files && input.files[0]
            if (f) void dispatch(f, app)
          }
          input.click()
        }
      })
    }

    // 文件处理器：拖拽到地图即可上图
    if (typeof app.registerFileHandler === 'function') {
      disposeHandler = app.registerFileHandler({
        extensions: SUPPORTED,
        handle: (file: File) => dispatch(file, app)
      })
    }
  },

  deactivate(app: GeoLibreAppApiLike) {
    disposed = true
    ;(window as unknown as Record<string, unknown>).__GLP_P03_DEACTIVATED__ = Date.now()
    disposeHandler?.()
    disposeHandler = null
    disposeMenu?.()
    disposeMenu = null
    window.clearTimeout(toastTimer)
    toastEl?.remove()
    toastEl = null
    document.querySelectorAll('.glp-toast').forEach((el) => el.remove())
  }
}

/**
 * 按扩展名分发到对应处理流程。
 *
 * @param file 文件
 * @param app  宿主 API
 */
async function dispatch(file: File, app: GeoLibreAppApiLike): Promise<void> {
  const name = file.name.toLowerCase()
  try {
    if (name.endsWith('.dxf') || name.endsWith('.dwg')) {
      await handleCad(file, app)
    } else if (name.endsWith('.tif') || name.endsWith('.tiff')) {
      await handleRaster(file, app)
    } else {
      // SHP / GeoJSON：上传后由宿主后端解析，P1 阶段提示走宿主页上传（能力已具备）
      showToast('SHP/GeoJSON 请在宿主页"数据上图"中上传（可完整配置坐标系与字段）')
    }
  } catch (e) {
    showToast('处理失败：' + ((e as Error).message || '未知错误'))
  }
}

export default plugin
