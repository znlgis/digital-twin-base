import request from '@/utils/request'

/**
 * 方案与版本接口（API-E701 ~ E712，详设 §6.8 表 6-14）。
 *
 * <p>字段口径以 P4 的 controller/DTO 为准：
 *   - 分页状态参数是 statuses（逗号分隔字符串），「只看本人」是 mine；
 *   - 发布不带请求体（P4 的 publish 只收路径参数）；
 *   - 共享是单目标（targetType + targetId），一次一条记录，重复共享由服务端更新原记录；
 *   - 回放只支持 afterSeq/pageSize，不支持按版本号回放——版本首帧要另取 E703 的 snapshot。</p>
 */

/** 归档生成版本（E701） */
export function archiveScheme(data) {
  return request({ url: '/emg/scheme/archive', method: 'post', data })
}

/** 版本列表（E702） */
export function listSchemeVersion(schemeId) {
  return request({ url: '/emg/scheme/' + schemeId + '/version', method: 'get' })
}

/** 版本详情（E703） */
export function getSchemeVersion(schemeId, versionNo) {
  return request({ url: '/emg/scheme/' + schemeId + '/version/' + versionNo, method: 'get' })
}

/** 恢复为新版本（E704，已归档版本不可变） */
export function restoreSchemeVersion(schemeId, versionNo, data) {
  return request({
    url: '/emg/scheme/' + schemeId + '/version/' + versionNo + '/restore',
    method: 'post',
    data
  })
}

/** 发布方案（E705，无请求体） */
export function publishScheme(schemeId) {
  return request({ url: '/emg/scheme/' + schemeId + '/publish', method: 'post' })
}

/** 共享方案（E706，单目标） */
export function shareScheme(schemeId, data) {
  return request({ url: '/emg/scheme/' + schemeId + '/share', method: 'post', data })
}

/** 撤销共享（E707） */
export function revokeSchemeShare(shareId) {
  return request({ url: '/emg/scheme/share/' + shareId, method: 'delete' })
}

/**
 * 方案检索（E708）。
 *
 * <p>服务端禁止无条件全表扫描：至少一个条件，或显式 mine=true。
 * 这里不替调用方补默认值，避免掩盖后端 6103 的真实原因。</p>
 */
export function listScheme(query) {
  return request({ url: '/emg/scheme/page', method: 'get', params: query })
}

/** 删除方案（E709，软删；共享中不可删 6026） */
export function delScheme(schemeId) {
  return request({ url: '/emg/scheme/' + schemeId, method: 'delete' })
}

/** 导出方案包（E710，任务式） */
export function exportScheme(schemeId) {
  return request({ url: '/emg/scheme/' + schemeId + '/export', method: 'get' })
}

/** 物化为平台图层（E711） */
export function materializeScheme(schemeId, data) {
  return request({ url: '/emg/scheme/' + schemeId + '/materialize', method: 'post', data })
}

/** 方案重放数据（E712，游标式；首帧来自 E703 快照） */
export function getSchemeReplay(schemeId, params) {
  return request({ url: '/emg/scheme/' + schemeId + '/replay', method: 'get', params })
}
