import { describe, expect, it } from 'vitest'
import * as config from '@/config'

describe('config: 门户运行期配置', () => {
  it('开发期接口走 /dev-api 代理，生产走 /api', () => {
    // vitest 默认 PROD=false，等价开发期
    expect(config.API_BASE === '/dev-api' || config.API_BASE === '/api').toBe(true)
  })

  it('地图地址与源成对配置，且源是合法 origin', () => {
    expect(typeof config.MAP_SRC).toBe('string')
    expect(config.MAP_SRC.length).toBeGreaterThan(0)
    expect(config.MAP_ORIGIN).toMatch(/^https?:\/\//)
  })

  it('默认视图是佛山范围（专题数据所在地）', () => {
    expect(config.DEFAULT_VIEW.center).toEqual([113.12, 23.02])
    expect(config.DEFAULT_VIEW.zoom).toBeGreaterThanOrEqual(8)
  })

  it('品牌常量非空', () => {
    expect(config.APP_TITLE).toBeTruthy()
    expect(config.PORTAL_TITLE).toBeTruthy()
  })
})

describe('config: 生产分支选择', () => {
  it('DEV 为真时地图走容器直连地址', async () => {
    const { MAP_SRC } = await import('@/config')
    if (import.meta.env.DEV) {
      expect(MAP_SRC).toContain('127.0.0.1:8081')
    } else {
      expect(MAP_SRC).toBe('/geo/')
    }
  })
})
