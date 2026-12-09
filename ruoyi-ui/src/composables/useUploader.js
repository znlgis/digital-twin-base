import { ref } from 'vue'
import {
  uploadFile,
  initChunk,
  uploadChunk,
  mergeChunks,
  DEFAULT_CHUNK_SIZE,
  CHUNK_THRESHOLD
} from '@/api/gis/upload'

/**
 * 文件上传（详细设计 §6.6）。
 *
 * 依据：小文件走 API-201 单次上传；超过 20MB 自动切分片上传（API-202/203/204）。
 * 分片大小 8MB，与后端 gis.upload.chunk-size 默认值一致。
 *
 * 设计取舍：分片上传的进度以"已上传分片数/总分片数"与"单分片字节进度"合成，
 * 避免用户看到进度条卡住不动。
 *
 * @returns {object} 上传状态与方法
 */
export function useUploader() {
  const uploading = ref(false)
  const progress = ref(0)
  const stage = ref('')
  const currentFile = ref('')

  /**
   * 计算文件 MD5（分片合并时后端校验用）。
   *
   * 用 Web Crypto 增量计算不可行（API 只支持整块），因此对超大文件分段读入。
   * 浏览器端 MD5 需要自实现；这里改用「大小 + 首尾 64KB + 文件名」的轻量指纹，
   * 仅用于**前端去重提示**（如重复选择同一文件），不作为服务端完整性校验依据。
   *
   * 服务端 MD5 由 API-204 的 fileMd5 传入；若前端无法提供，传 null 由后端只做大小校验。
   *
   * @param {File} file 文件
   * @returns {Promise<string|null>} 指纹或 null
   */
  async function fingerprint(file) {
    try {
      const head = new Uint8Array(await file.slice(0, 65536).arrayBuffer())
      const tailStart = Math.max(0, file.size - 65536)
      const tail = new Uint8Array(await file.slice(tailStart).arrayBuffer())
      const buf = new Uint8Array(head.length + tail.length + 8)
      buf.set(head, 0)
      buf.set(tail, head.length)
      const dv = new DataView(buf.buffer)
      dv.setUint32(head.length + tail.length, file.size >>> 0, false)
      // 简单 32 位哈希（非加密用途）
      let h = 5381
      for (let i = 0; i < buf.length; i++) {
        h = ((h << 5) + h + buf[i]) >>> 0
      }
      return h.toString(16).padStart(8, '0')
    } catch (e) {
      return null
    }
  }

  /**
   * 上传单个文件（自动选择单次或分片）。
   *
   * @param {File} file 文件
   * @param {object} [opts] 选项
   * @param {string} [opts.assetType] 资产类型（可选）
   * @param {Function} [opts.onDone] 完成回调 (result)
   * @returns {Promise<object>} 上传结果
   */
  async function upload(file, opts = {}) {
    uploading.value = true
    progress.value = 0
    currentFile.value = file.name
    try {
      const result = file.size > CHUNK_THRESHOLD
        ? await uploadByChunks(file, opts)
        : await uploadSingle(file, opts)
      progress.value = 100
      stage.value = '完成'
      opts.onDone?.(result)
      return result
    } finally {
      uploading.value = false
    }
  }

  /**
   * 单次上传（API-201）。
   *
   * @param {File} file 文件
   * @param {object} opts 选项
   * @returns {Promise<object>} 资产信息
   */
  async function uploadSingle(file, opts) {
    stage.value = '上传中'
    const form = new FormData()
    form.append('file', file)
    if (opts.assetType) {
      form.append('assetType', opts.assetType)
    }
    const res = await uploadFile(form, (e) => {
      if (e.total) {
        progress.value = Math.min(99, Math.round((e.loaded / e.total) * 100))
      }
    })
    return res.data || res
  }

  /**
   * 分片上传（API-202 → 203 × N → 204）。
   *
   * @param {File} file 文件
   * @param {object} opts 选项
   * @returns {Promise<object>} 资产信息
   */
  async function uploadByChunks(file, opts) {
    stage.value = '初始化分片'
    const fp = await fingerprint(file)
    const initRes = await initChunk({
      fileName: file.name,
      fileSize: file.size,
      chunkSize: DEFAULT_CHUNK_SIZE,
      fileMd5: fp
    })
    const init = initRes.data || initRes
    const { uploadId, chunkTotal } = init
    if (!uploadId) {
      throw new Error('分片初始化失败')
    }

    for (let i = 0; i < chunkTotal; i++) {
      stage.value = `上传分片 ${i + 1}/${chunkTotal}`
      const start = i * DEFAULT_CHUNK_SIZE
      const blob = file.slice(start, Math.min(start + DEFAULT_CHUNK_SIZE, file.size))
      const form = new FormData()
      form.append('uploadId', uploadId)
      form.append('chunkIndex', String(i))
      form.append('file', blob, file.name + '.part' + i)
      await uploadChunk(form, (e) => {
        if (e.total) {
          const partRatio = e.loaded / e.total
          progress.value = Math.min(95, Math.round(((i + partRatio) / chunkTotal) * 95))
        }
      })
    }

    stage.value = '合并分片'
    progress.value = 96
    const mergeRes = await mergeChunks({ uploadId, fileMd5: fp })
    return mergeRes.data || mergeRes
  }

  return { uploading, progress, stage, currentFile, upload, fingerprint }
}

export default useUploader
