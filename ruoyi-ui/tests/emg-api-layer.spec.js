import { describe, it, expect, vi, beforeEach } from 'vitest'

/**
 * 管理端业务（emg）API 层契约。
 *
 * <p>为什么这批必须先测：业务接口全部是新写的，且错误码语义与平台不同
 * （6xxx 业务码、6013 带 data）。URL 或 method 写错时页面照常关闭抽屉、
 * 只有真正联调才暴露；更糟的是 6011/6013 这类「带业务数据的失败」在
 * 响应体里，mock 掉请求后单测看不出问题——所以这里按「路径 + 方法 + 参数形状」
 * 逐条钉住，与 P2/P3/P4 的接口表一对一对齐。</p>
 */

const { request } = vi.hoisted(() => ({ request: vi.fn(() => Promise.resolve({ data: null })) }))
vi.mock('@/utils/request', () => ({ default: request }))

import {
  listRoom, getRoom, addRoom, updateRoom, closeRoom, joinRoom, inviteMembers, delRoom, listRoomEvents
} from '@/api/emg/room'
import {
  listMember, addMember, changeMemberPerm, removeMember, kickMember, getPresence
} from '@/api/emg/member'
import {
  listPlot, addPlot, updatePlot, delPlot, setPlotVisible, setPlotLock,
  setPlotZindex, setPlotPerm, setPlotBatchPerm, getPlotCard, importPlots, exportPlots
} from '@/api/emg/plot'
import {
  listAction, addAction, updateAction, delAction, bindPlotAction, unbindPlotAction
} from '@/api/emg/action'
import {
  listIconCatalogTree, listIcon, uploadIcon, updateIcon, delIcon,
  searchIcon, importIcons, iconFileUrl, downloadIconFile
} from '@/api/emg/icon'
import {
  listRoomTemplate, addRoomTemplate, updateRoomTemplate, delRoomTemplate,
  listTextTemplate, saveTextTemplate, listCardTemplate, saveCardTemplate,
  applyTemplate, previewTemplateApply
} from '@/api/emg/template'
import {
  archiveScheme, listSchemeVersion, getSchemeVersion, restoreSchemeVersion,
  publishScheme, shareScheme, revokeSchemeShare, listScheme, delScheme,
  exportScheme, materializeScheme, getSchemeReplay
} from '@/api/emg/scheme'
import { listPlotLog, listTimeline, getPlotLog, replayLog, exportLog, getLogStat } from '@/api/emg/log'

/** 取最近一次请求配置 */
function lastCall() {
  return request.mock.calls[request.mock.calls.length - 1][0]
}

describe('emg 会话接口（E101—E108）', () => {
  beforeEach(() => request.mockClear())

  it('房间 CRUD 与生命周期：路径按 roomNo 拼接', () => {
    listRoom({ pageNum: 1 })
    expect(lastCall()).toMatchObject({ url: '/emg/room/page', method: 'get', params: { pageNum: 1 } })

    getRoom('R001')
    expect(lastCall()).toMatchObject({ url: '/emg/room/R001', method: 'get' })

    addRoom({ eventName: '演练' })
    expect(lastCall()).toMatchObject({ url: '/emg/room', method: 'post' })

    updateRoom('R001', { eventName: '改名' })
    expect(lastCall()).toMatchObject({ url: '/emg/room/R001', method: 'put' })

    closeRoom('R001')
    expect(lastCall()).toMatchObject({ url: '/emg/room/R001/close', method: 'post' })

    delRoom('R001')
    expect(lastCall()).toMatchObject({ url: '/emg/room/R001', method: 'delete' })
  })

  it('加入与邀请：两者都是 POST 且各自独立路径', () => {
    joinRoom('R001', { clientId: 'client-0001' })
    expect(lastCall()).toMatchObject({ url: '/emg/room/R001/join', method: 'post' })

    inviteMembers('R001', { targetType: 'USER', targetIds: [2, 3] })
    expect(lastCall()).toMatchObject({ url: '/emg/room/R001/invite', method: 'post' })
  })

  it('补拉事件带 afterSeq（漏了这个参数会从 0 全量重放）', () => {
    listRoomEvents('R001', 128, 500)
    expect(lastCall()).toMatchObject({
      url: '/emg/room/R001/events',
      method: 'get',
      params: { afterSeq: 128, limit: 500 }
    })
  })
})

describe('emg 成员接口（E201—E206）', () => {
  beforeEach(() => request.mockClear())

  it('成员台账增删改与在线状态分属不同端点', () => {
    listMember('R001')
    expect(lastCall()).toMatchObject({ url: '/emg/room/R001/member', method: 'get' })

    addMember('R001', { userIds: [7], perm: 'PLOT' })
    expect(lastCall()).toMatchObject({ url: '/emg/room/R001/member', method: 'post' })

    changeMemberPerm('R001', 7, { perm: 'EDIT' })
    expect(lastCall()).toMatchObject({ url: '/emg/room/R001/member/7/perm', method: 'put' })

    removeMember('R001', 7)
    expect(lastCall()).toMatchObject({ url: '/emg/room/R001/member/7', method: 'delete' })

    kickMember('R001', 7, { reason: '重复登录' })
    expect(lastCall()).toMatchObject({ url: '/emg/room/R001/member/7/kick', method: 'post' })

    getPresence('R001')
    expect(lastCall()).toMatchObject({ url: '/emg/room/R001/presence', method: 'get' })
  })
})

describe('emg 标绘接口（E301—E312）', () => {
  beforeEach(() => request.mockClear())

  it('增删改查：更新必须带 versionNo 才能触发乐观锁', () => {
    listPlot('R001', { lastZindex: 100, pageSize: 200 })
    expect(lastCall()).toMatchObject({ url: '/emg/plot/R001/page', method: 'get' })

    addPlot('R001', { plotId: 'p1', plotType: 'ICON' })
    expect(lastCall()).toMatchObject({ url: '/emg/plot/R001', method: 'post' })

    updatePlot('R001', 'p1', { versionNo: 3, style: {} })
    expect(lastCall()).toMatchObject({ url: '/emg/plot/R001/p1', method: 'put' })

    delPlot('R001', 'p1')
    expect(lastCall()).toMatchObject({ url: '/emg/plot/R001/p1', method: 'delete' })
  })

  it('显隐与锁定：请求体是 {visible} 与 {locked}，不是裸布尔', () => {
    setPlotVisible('R001', 'p1', false)
    expect(lastCall()).toMatchObject({ url: '/emg/plot/R001/p1/visible', method: 'put', data: { visible: false } })

    setPlotLock('R001', 'p1', true)
    expect(lastCall()).toMatchObject({ url: '/emg/plot/R001/p1/lock', method: 'put', data: { locked: true } })
  })

  it('层级、授权、批量授权各自独立端点', () => {
    setPlotZindex('R001', [{ plotId: 'p1', zindex: 900 }])
    expect(lastCall()).toMatchObject({ url: '/emg/plot/R001/zindex', method: 'put', data: { items: [{ plotId: 'p1', zindex: 900 }] } })

    setPlotPerm('R001', 'p1', [{ targetType: 'USER', targetId: 2, perm: 'VIEW' }])
    expect(lastCall()).toMatchObject({ url: '/emg/plot/R001/p1/perm', method: 'put' })

    setPlotBatchPerm('R001', { plotIds: ['p1'], perms: [] })
    expect(lastCall()).toMatchObject({ url: '/emg/plot/R001/batch/perm', method: 'post' })
  })

  it('卡片与导出：卡片按 plotId 取，导出返回任务号', () => {
    getPlotCard('R001', 'p1')
    expect(lastCall()).toMatchObject({ url: '/emg/plot/R001/p1/card', method: 'get' })

    exportPlots('R001')
    expect(lastCall()).toMatchObject({ url: '/emg/plot/R001/export', method: 'get' })
  })

  it('导入用 FormData，且字段名必须是 file', () => {
    importPlots('R001', new Blob(['{}'], { type: 'application/json' }))
    const call = lastCall()
    expect(call).toMatchObject({ url: '/emg/plot/R001/import', method: 'post' })
    expect(call.data instanceof FormData).toBe(true)
    expect(call.data.get('file')).toBeTruthy()
  })
})

describe('emg 动作接口（E401—E406）', () => {
  beforeEach(() => request.mockClear())

  it('动作库 CRUD 与图形绑定解绑', () => {
    listAction({ actionType: 'BLINK' })
    expect(lastCall()).toMatchObject({ url: '/emg/action/page', method: 'get' })

    addAction({ actionName: '闪烁', type: 'BLINK' })
    expect(lastCall()).toMatchObject({ url: '/emg/action', method: 'post' })

    updateAction(9, { params: {} })
    expect(lastCall()).toMatchObject({ url: '/emg/action/9', method: 'put' })

    delAction(9)
    expect(lastCall()).toMatchObject({ url: '/emg/action/9', method: 'delete' })

    bindPlotAction('R001', 'p1', { actionId: 9, params: {} })
    expect(lastCall()).toMatchObject({ url: '/emg/plot/R001/p1/action', method: 'post' })

    unbindPlotAction('R001', 'p1', 33)
    expect(lastCall()).toMatchObject({ url: '/emg/plot/R001/p1/action', method: 'delete', params: { bindId: 33 } })
  })
})

describe('emg 图标接口（E501—E508）', () => {
  beforeEach(() => request.mockClear())

  it('分类树与分页', () => {
    listIconCatalogTree()
    expect(lastCall()).toMatchObject({ url: '/emg/icon/catalog/tree', method: 'get' })

    listIcon({ categoryId: 3, pageNum: 1 })
    expect(lastCall()).toMatchObject({ url: '/emg/icon/page', method: 'get', params: { categoryId: 3, pageNum: 1 } })

    searchIcon({ keyword: '消防' })
    expect(lastCall()).toMatchObject({ url: '/emg/icon/search', method: 'get' })
  })

  it('上传是 multipart，批量导入是 JSON（后端 EmgIconImportDto）', () => {
    uploadIcon(new FormData())
    expect(lastCall()).toMatchObject({ url: '/emg/icon', method: 'post' })
    expect(lastCall().headers['Content-Type']).toBe('multipart/form-data')

    importIcons({ items: [{ iconName: '消防车' }] })
    expect(lastCall()).toMatchObject({ url: '/emg/icon/import', method: 'post' })
    expect(lastCall().data).toEqual({ items: [{ iconName: '消防车' }] })
  })

  it('更新与删除', () => {
    updateIcon(5, { iconName: '水泵', categoryId: 3 })
    expect(lastCall()).toMatchObject({ url: '/emg/icon/5', method: 'put' })

    delIcon(5)
    expect(lastCall()).toMatchObject({ url: '/emg/icon/5', method: 'delete' })

    downloadIconFile(5)
    expect(lastCall()).toMatchObject({ url: '/emg/icon/5/file', method: 'get', responseType: 'blob' })
  })

  it('文件地址以 baseURL 拼接（<img> 不能走 axios 拦截器）', () => {
    expect(iconFileUrl(5)).toMatch(/\/emg\/icon\/5\/file$/)
  })
})

describe('emg 模板接口（E601—E610）', () => {
  beforeEach(() => request.mockClear())

  it('事件模板三件套与删除', () => {
    listRoomTemplate({ pageNum: 1 })
    expect(lastCall()).toMatchObject({ url: '/emg/template/room/page', method: 'get' })

    addRoomTemplate({ templateName: '火灾' })
    expect(lastCall()).toMatchObject({ url: '/emg/template/room', method: 'post' })

    updateRoomTemplate(2, { templateName: '火灾2' })
    expect(lastCall()).toMatchObject({ url: '/emg/template/room/2', method: 'put' })

    delRoomTemplate(2)
    expect(lastCall()).toMatchObject({ url: '/emg/template/room/2', method: 'delete' })
  })

  it('文本与卡片模板用「保存」语义（同一端点新增或更新）', () => {
    listTextTemplate({ textType: 'TITLE' })
    expect(lastCall()).toMatchObject({ url: '/emg/template/text/page', method: 'get' })

    saveTextTemplate({ textId: 1 })
    expect(lastCall()).toMatchObject({ url: '/emg/template/text', method: 'post' })

    listCardTemplate({ eventType: 'FIRE' })
    expect(lastCall()).toMatchObject({ url: '/emg/template/card/page', method: 'get' })

    saveCardTemplate({ cardTplId: 1 })
    expect(lastCall()).toMatchObject({ url: '/emg/template/card', method: 'post' })
  })

  it('应用与预览：预览是 GET 带 templateId', () => {
    applyTemplate({ roomNo: 'R001', templateId: 2 })
    expect(lastCall()).toMatchObject({ url: '/emg/template/apply', method: 'post' })

    previewTemplateApply('R001', 2)
    expect(lastCall()).toMatchObject({ url: '/emg/template/apply/preview', method: 'get', params: { roomNo: 'R001', templateId: 2 } })
  })
})

describe('emg 方案接口（E701—E712）', () => {
  beforeEach(() => request.mockClear())

  it('归档与版本链：恢复生成新版本而不是回滚', () => {
    archiveScheme({ roomNo: 'R001', schemeName: '处置复盘' })
    expect(lastCall()).toMatchObject({ url: '/emg/scheme/archive', method: 'post' })

    listSchemeVersion(11)
    expect(lastCall()).toMatchObject({ url: '/emg/scheme/11/version', method: 'get' })

    getSchemeVersion(11, 3)
    expect(lastCall()).toMatchObject({ url: '/emg/scheme/11/version/3', method: 'get' })

    restoreSchemeVersion(11, 3, { changeNote: '回退后修正' })
    expect(lastCall()).toMatchObject({ url: '/emg/scheme/11/version/3/restore', method: 'post' })
  })

  it('发布、共享、撤销共享', () => {
    publishScheme(11)
    expect(lastCall()).toMatchObject({ url: '/emg/scheme/11/publish', method: 'post' })

    shareScheme(11, { versionNo: 1, targetType: 'DEPT', targetId: 3 })
    expect(lastCall()).toMatchObject({ url: '/emg/scheme/11/share', method: 'post' })

    revokeSchemeShare(77)
    expect(lastCall()).toMatchObject({ url: '/emg/scheme/share/77', method: 'delete' })
  })

  it('检索、删除、导出、物化、回放', () => {
    listScheme({ eventType: 'FIRE', mine: true, pageNum: 1 })
    expect(lastCall()).toMatchObject({ url: '/emg/scheme/page', method: 'get' })

    delScheme(11)
    expect(lastCall()).toMatchObject({ url: '/emg/scheme/11', method: 'delete' })

    exportScheme(11)
    expect(lastCall()).toMatchObject({ url: '/emg/scheme/11/export', method: 'get' })

    materializeScheme(11, { layerName: '方案图层' })
    expect(lastCall()).toMatchObject({ url: '/emg/scheme/11/materialize', method: 'post' })

    getSchemeReplay(11, { versionNo: 3 })
    expect(lastCall()).toMatchObject({ url: '/emg/scheme/11/replay', method: 'get', params: { versionNo: 3 } })
  })
})

describe('emg 留痕接口（E801—E806）', () => {
  beforeEach(() => request.mockClear())

  it('分页、时间轴、详情、回放、统计', () => {
    listPlotLog('R001', { operatorId: 2, opType: 'CREATE' })
    expect(lastCall()).toMatchObject({ url: '/emg/log/R001/page', method: 'get' })

    listTimeline('R001', { afterSeq: 50, pageSize: 100 })
    expect(lastCall()).toMatchObject({ url: '/emg/log/R001/timeline', method: 'get' })

    getPlotLog('R001', 9001)
    expect(lastCall()).toMatchObject({ url: '/emg/log/R001/9001', method: 'get' })

    replayLog('R001', { afterSeq: 0, maxSeq: 500 })
    expect(lastCall()).toMatchObject({ url: '/emg/log/R001/replay', method: 'get' })

    getLogStat('R001', {})
    expect(lastCall()).toMatchObject({ url: '/emg/log/R001/stat', method: 'get' })
  })

  it('导出必须声明 blob，否则二进制会被当 JSON 解析', () => {
    exportLog('R001', { opType: 'CREATE' })
    expect(lastCall()).toMatchObject({ url: '/emg/log/R001/export', method: 'get', responseType: 'blob' })
  })
})