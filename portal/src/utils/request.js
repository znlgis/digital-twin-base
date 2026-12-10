import axios from 'axios'
import { ElNotification, ElMessageBox, ElMessage, ElLoading } from 'element-plus'
import { getToken } from '@/utils/auth'
import errorCode from '@/utils/errorCode'
import { tansParams, blobValidate } from '@/utils/params'
import { saveAs } from 'file-saver'
import { API_BASE } from '@/config'
import useUserStore from '@/store/modules/user'

/**
 * 门户 HTTP 客户端。
 *
 * 与管理端 ruoyi-ui 的 request.js 同源同约定（响应体 {code,msg,data}、401 重新登录、
 * 防重复提交），差异只有三处：
 *   1. baseURL 取 src/config.js 的 API_BASE，不依赖 .env；
 *   2. 401 跳登录页用门户自己的路由（/portal/login），不拼 BASE_URL + 'index'；
 *   3. 下载类接口按后端返回的导出记录处理，仍保留 blob 兜底。
 */

/** 是否正在弹「重新登录」确认框，避免多个并发 401 叠出多个框 */
export const isRelogin = { show: false }

const service = axios.create({
  baseURL: API_BASE,
  timeout: 20000,
  headers: { 'Content-Type': 'application/json;charset=utf-8' }
})

service.interceptors.request.use(config => {
  const isToken = (config.headers || {}).isToken === false
  const isRepeatSubmit = (config.headers || {}).repeatSubmit === false
  const interval = (config.headers || {}).interval || 1000
  if (getToken() && !isToken) {
    config.headers['Authorization'] = 'Bearer ' + getToken()
  }
  // GET 参数序列化（数组、对象统一成 a=1&b[x]=2 形式，与服务端 tansParams 契约一致）
  if (config.method === 'get' && config.params) {
    let url = config.url + '?' + tansParams(config.params)
    url = url.slice(0, -1)
    config.params = {}
    config.url = url
  }
  if (!isRepeatSubmit && (config.method === 'post' || config.method === 'put')) {
    const requestObj = {
      url: config.url,
      data: typeof config.data === 'object' ? JSON.stringify(config.data) : config.data,
      time: new Date().getTime()
    }
    const requestSize = Object.keys(JSON.stringify(requestObj)).length
    const limitSize = 5 * 1024 * 1024
    if (requestSize >= limitSize) {
      console.warn(`[${config.url}]: 请求数据大小超出允许的5M限制，无法进行防重复提交验证。`)
      return config
    }
    const sessionObj = sessionStorage.getItem('portal-session-obj')
    if (!sessionObj) {
      sessionStorage.setItem('portal-session-obj', JSON.stringify(requestObj))
    } else {
      const s = JSON.parse(sessionObj)
      if (s.data === requestObj.data && requestObj.time - s.time < interval && s.url === requestObj.url) {
        const message = '数据正在处理，请勿重复提交'
        console.warn(`[${s.url}]: ` + message)
        return Promise.reject(new Error(message))
      }
      sessionStorage.setItem('portal-session-obj', JSON.stringify(requestObj))
    }
  }
  return config
}, error => {
  console.error(error)
  return Promise.reject(error)
})

service.interceptors.response.use(res => {
    const code = res.data.code || 200
    const msg = errorCode[code] || res.data.msg || errorCode['default']
    if (res.request.responseType === 'blob' || res.request.responseType === 'arraybuffer') {
      return res.data
    }
    if (code === 401) {
      if (!isRelogin.show) {
        isRelogin.show = true
        ElMessageBox.confirm('登录状态已过期，您可以继续留在该页面，或者重新登录', '系统提示', {
          confirmButtonText: '重新登录',
          cancelButtonText: '取消',
          type: 'warning'
        }).then(() => {
          isRelogin.show = false
          useUserStore().logOut().then(() => {
            // 门户部署在 /portal/，登录页固定 /portal/login，不用 BASE_URL 拼 'index'
            window.location.href = import.meta.env.BASE_URL + 'login'
          })
        }).catch(() => {
          isRelogin.show = false
        })
      }
      return Promise.reject('无效的会话，或者会话已过期，请重新登录。')
    } else if (code === 500) {
      ElMessage({ message: msg, type: 'error' })
      return Promise.reject(new Error(msg))
    } else if (code === 601) {
      ElMessage({ message: msg, type: 'warning' })
      return Promise.reject(new Error(msg))
    } else if (code !== 200) {
      ElNotification.error({ title: msg })
      return Promise.reject('error')
    } else {
      return Promise.resolve(res.data)
    }
  },
  error => {
    console.error(error)
    let { message } = error
    if (message == 'Network Error') {
      message = '后端接口连接异常'
    } else if (message.includes('timeout')) {
      message = '系统接口请求超时'
    } else if (message.includes('Request failed with status code')) {
      message = '系统接口' + message.slice(-3) + '异常'
    }
    ElMessage({ message, type: 'error', duration: 5000 })
    return Promise.reject(error)
  }
)

/**
 * 通用下载（导出类接口返回文件流时使用）。
 *
 * @param {string} url      请求地址
 * @param {object} params   请求参数（form 编码）
 * @param {string} filename 保存文件名
 * @param {object} config   覆盖项
 * @returns {Promise<void>} 下载完成
 */
export function download(url, params, filename, config) {
  const loadingInstance = ElLoading.service({ text: '正在下载数据，请稍候', background: 'rgba(0, 0, 0, 0.7)' })
  return service.post(url, params, {
    transformRequest: [(p) => tansParams(p)],
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    responseType: 'blob',
    ...config
  }).then(async (data) => {
    const isBlob = blobValidate(data)
    if (isBlob) {
      saveAs(new Blob([data]), filename)
    } else {
      const resText = await data.text()
      const rspObj = JSON.parse(resText)
      const errMsg = errorCode[rspObj.code] || rspObj.msg || errorCode['default']
      ElMessage.error(errMsg)
    }
  }).catch((r) => {
    console.error(r)
    ElMessage.error('下载文件出现错误，请联系管理员！')
  }).finally(() => {
    loadingInstance.close()
  })
}

export default service
