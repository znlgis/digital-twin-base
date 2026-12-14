import request from '@/utils/request'

/**
 * 图标库接口（API-E501 ~ E508，详设 §6.7 表 6-12）。
 *
 * <p>字段口径以 P4 的 EmgIconVo / EmgIconCatalogNodeVo 为准：分类键是 categoryId、
 * 分类名是 categoryName；上传时 categoryId 为**必填**（后端 @RequestParam 无 required=false）。
 * 早期按详设文字写成 catalogId，联调时会导致「分类筛选恒为空」与上传 400。</p>
 *
 * <p>图标文件不进数据库：位图经 SPI-05 落平台存储，读取统一走 E508 按 id 取流。</p>
 */

/** 图标分类树（E501） */
export function listIconCatalogTree() {
  return request({ url: '/emg/icon/catalog/tree', method: 'get' })
}

/**
 * 图标分页（E502）。
 *
 * @param {object} query categoryId / keyword / status / pageNum / pageSize
 */
export function listIcon(query) {
  return request({ url: '/emg/icon/page', method: 'get', params: query })
}

/**
 * 上传图标（E503，multipart）。
 *
 * <p>categoryId 必填、keywords 可选；页面侧要先按扩展名与体积拦一次，
 * 让用户立刻看到「格式不支持」，而不是等一次往返才收到 6107。</p>
 *
 * @param {FormData} form 含 file、iconName、iconCode、categoryId、keywords
 */
export function uploadIcon(form) {
  return request({
    url: '/emg/icon',
    method: 'post',
    data: form,
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}

/** 更新图标（E504，只改元数据，不换文件） */
export function updateIcon(id, data) {
  return request({ url: '/emg/icon/' + id, method: 'put', data })
}

/** 删除图标（E505，被引用时 6022，只能停用） */
export function delIcon(id) {
  return request({ url: '/emg/icon/' + id, method: 'delete' })
}

/** 关键词检索（E506，keyword 必填；名称模糊、编码精确由服务端判定） */
export function searchIcon(params) {
  return request({ url: '/emg/icon/search', method: 'get', params })
}

/**
 * 批量导入（E507）。
 *
 * <p>后端入参是 JSON（EmgIconImportDto：{ items: [...] }）而不是压缩包 multipart，
 * 因此页面的「导入」是解析 JSON 后提交，不是上传 zip。</p>
 */
export function importIcons(data) {
  return request({ url: '/emg/icon/import', method: 'post', data })
}

/**
 * 图标文件地址（E508）。
 *
 * <p>返回 URL 而不是发请求：&lt;img src&gt; 要的是地址；用 axios 拉 blob 再转
 * objectURL 多一层泄漏风险（忘记 revoke 会一直占内存）。</p>
 */
export function iconFileUrl(id) {
  const base = import.meta.env.VITE_APP_BASE_API || ''
  return base + '/emg/icon/' + id + '/file'
}

/** 图标文件流（E508，需要自行处理 blob 时用） */
export function downloadIconFile(id) {
  return request({ url: '/emg/icon/' + id + '/file', method: 'get', responseType: 'blob' })
}
