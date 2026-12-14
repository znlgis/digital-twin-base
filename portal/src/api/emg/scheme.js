import request from '@/utils/request'

/**
 * 方案接口（门户只读 + 版本恢复）。
 *
 * <p>字段口径以 P4 的 controller/VO 为准：
 *   - 检索状态参数是 statuses（逗号分隔），「只看本人」是 mine；
 *   - 重放只支持游标（afterSeq/pageSize），版本首帧来自 E703 的 snapshot。</p>
 */

/** 方案检索（E708） */
export function listScheme(query) {
  return request({ url: '/emg/scheme/page', method: 'get', params: query })
}

/** 版本列表（E702） */
export function listSchemeVersion(schemeId) {
  return request({ url: '/emg/scheme/' + schemeId + '/version', method: 'get' })
}

/** 版本详情（E703，含首帧快照 snapshot） */
export function getSchemeVersion(schemeId, versionNo) {
  return request({ url: '/emg/scheme/' + schemeId + '/version/' + versionNo, method: 'get' })
}

/** 重放数据（E712，游标式） */
export function getSchemeReplay(schemeId, params) {
  return request({ url: '/emg/scheme/' + schemeId + '/replay', method: 'get', params })
}
