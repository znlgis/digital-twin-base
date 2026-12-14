import { onBeforeUnmount, ref, shallowRef } from 'vue'
import { project, unproject, isOverlaySupported } from '@/utils/emgProjection'

/**
 * 业务叠加层的视口同步。
 *
 * <p>MapFrame 只暴露 embed 客户端；视口参数与画布尺寸要业务自己维护：
 *   1. 视口：ready 后取一次 getViewport，之后订阅 viewChanged（缩放/平移都会推）；
 *   2. 尺寸：用 ResizeObserver 跟容器走，而不是 window.resize —— 侧栏折叠时
 *      窗口尺寸没变但画布变了，只听 window.resize 会让图形整体偏移。</p>
 *
 * <p>组件卸载时必须解除订阅与 Observer，否则同一页面切换房间会叠加多份监听，
 * 表现为光标越拖越卡。</p>
 */
export function useEmgViewport() {
  /** 当前视口（embed Viewport 结构） */
  const viewport = ref(null)
  /** 画布尺寸（CSS 像素） */
  const size = ref({ width: 0, height: 0 })
  /** 叠加层是否可渲染（bearing/pitch 为 0 才可） */
  const supported = ref(true)

  const client = shallowRef(null)
  let unsubscribe = null
  let observer = null
  let element = null

  /**
   * 绑定地图客户端：拉一次视口并订阅变化。
   *
   * @param {object} instance embed 客户端
   */
  async function attach(instance) {
    detach()
    if (!instance) return
    client.value = instance
    try {
      viewport.value = await instance.getViewport()
      supported.value = isOverlaySupported(viewport.value)
    } catch (e) {
      // 视口取不到时叠加层隐藏，不阻断地图本身
      viewport.value = null
    }
    if (typeof instance.on === 'function') {
      unsubscribe = instance.on('viewChanged', (next) => {
        viewport.value = next
        supported.value = isOverlaySupported(next)
      })
    }
  }

  /**
   * 绑定画布容器：跟随尺寸变化。
   *
   * @param {HTMLElement} el 容器
   */
  function bindElement(el) {
    unbindElement()
    element = el
    if (!el) return
    updateSize()
    if (typeof ResizeObserver !== 'undefined') {
      observer = new ResizeObserver(updateSize)
      observer.observe(el)
    }
  }

  function updateSize() {
    if (!element) return
    const rect = element.getBoundingClientRect()
    size.value = { width: rect.width, height: rect.height }
  }

  /** 经纬度 → 画布像素 */
  function projectCoord(coordinate) {
    return project(coordinate, viewport.value || { center: [0, 0], zoom: 2 }, size.value)
  }

  /** 画布像素 → 经纬度 */
  function unprojectPixel(point) {
    return unproject(point, viewport.value || { center: [0, 0], zoom: 2 }, size.value)
  }

  function unbindElement() {
    if (observer) {
      observer.disconnect()
      observer = null
    }
    element = null
  }

  /** 解除全部订阅 */
  function detach() {
    if (typeof unsubscribe === 'function') {
      try {
        unsubscribe()
      } catch (e) {
        // 已解除
      }
    }
    unsubscribe = null
    client.value = null
  }

  /**
   * 把视口移动到一组坐标的外包框（定位/回放用）。
   *
   * @param {Array} coordinates [[lon,lat], ...]
   * @param {number} [padding] 额外层级留白
   */
  async function fitBounds(coordinates, padding = 1) {
    if (!client.value || !coordinates || !coordinates.length) return
    const lons = coordinates.map((c) => Number(c[0]))
    const lats = coordinates.map((c) => Number(c[1]))
    const minLon = Math.min(...lons)
    const maxLon = Math.max(...lons)
    const minLat = Math.min(...lats)
    const maxLat = Math.max(...lats)
    try {
      await client.value.setView({
        bbox: [minLon, minLat, maxLon, maxLat],
        duration: 600
      })
      // bbox 相等（单点）时 setView 可能不缩放，补一次中心定位
      if (minLon === maxLon && minLat === maxLat) {
        await client.value.setView({ center: [minLon, minLat], zoom: 14 + padding, duration: 600 })
      }
    } catch (e) {
      // 定位失败不阻断（§5.4 异常处理「定位暂不可用」由调用方提示）
    }
  }

  onBeforeUnmount(() => {
    detach()
    unbindElement()
  })

  return { viewport, size, supported, attach, bindElement, projectCoord, unprojectPixel, fitBounds }
}
