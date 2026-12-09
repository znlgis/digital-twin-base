import request from '@/utils/request'

/**
 * GIS 文件上传接口（API-201 ~ API-204）。
 *
 * 依据：详细设计 §6.6。小文件走单次上传，大文件走分片上传。
 * 分片大小默认 8MB（与后端 gis.upload.chunk-size 一致）。
 */

/** 默认分片大小 8MB */
export const DEFAULT_CHUNK_SIZE = 8 * 1024 * 1024

/** 超过该大小改走分片上传 */
export const CHUNK_THRESHOLD = 20 * 1024 * 1024

/** 单文件上传（API-201） */
export function uploadFile(formData, onProgress) {
  return request({
    url: '/gis/upload',
    method: 'post',
    data: formData,
    headers: { 'Content-Type': 'multipart/form-data' },
    onUploadProgress: onProgress
  })
}

/** 分片初始化（API-202） */
export function initChunk(data) {
  return request({ url: '/gis/upload/chunk/init', method: 'post', data })
}

/** 上传分片（API-203） */
export function uploadChunk(formData, onProgress) {
  return request({
    url: '/gis/upload/chunk',
    method: 'post',
    data: formData,
    headers: { 'Content-Type': 'multipart/form-data' },
    onUploadProgress: onProgress
  })
}

/** 合并分片（API-204） */
export function mergeChunks(data) {
  return request({ url: '/gis/upload/chunk/merge', method: 'post', data })
}
