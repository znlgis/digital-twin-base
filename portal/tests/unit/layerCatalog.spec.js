import { describe, expect, it } from 'vitest'
import { buildLayerTree, isLayerOnMap, pickServiceUrl } from '@/utils/layerCatalog'

const catalogs = [
  { catalogId: 1, catalogName: '测试目录', children: [{ catalogId: 2, catalogName: '子目录', children: [] }] },
  { catalogId: 3, catalogName: '空目录', children: [] }
]
const layers = [
  { layerId: 11, catalogId: 1, layerName: '测试POI' },
  { layerId: 12, catalogId: 2, layerName: '子图层' },
  { layerId: 13, catalogId: 99, layerName: '孤儿图层' },
  { layerId: 14, catalogId: null, layerName: '无目录图层' }
]

describe('layerCatalog: buildLayerTree', () => {
  it('目录在前、图层在后，并保留子目录', () => {
    const tree = buildLayerTree(catalogs, layers)
    expect(tree).toHaveLength(3)
    expect(tree[0].label).toBe('测试目录')
    expect(tree[0].children.map((c) => c.label)).toEqual(['子目录', '测试POI'])
    expect(tree[0].children[0].children[0].label).toBe('子图层')
  })

  it('节点类型与 key 正确', () => {
    const tree = buildLayerTree(catalogs, layers)
    expect(tree[0].nodeKey).toBe('catalog_1')
    expect(tree[0].nodeType).toBe('catalog')
    const layerNode = tree[0].children.find((c) => c.nodeType === 'layer')
    expect(layerNode.nodeKey).toBe('layer_11')
    expect(layerNode.layerId).toBe(11)
  })

  it('未关联目录、以及目录不存在的图层都挂到「未分类」，不静默丢数据', () => {
    const tree = buildLayerTree(catalogs, layers)
    const orphanCatalog = tree.find((n) => n.label === '未分类')
    expect(orphanCatalog).toBeTruthy()
    expect(orphanCatalog.children.map((c) => c.layerId).sort((a, b) => a - b)).toEqual([13, 14])
  })

  it('没有孤儿图层时不生成未分类节点', () => {
    const tree = buildLayerTree(catalogs, [layers[0]])
    expect(tree.find((n) => n.label === '未分类')).toBeUndefined()
  })

  it('空输入返回空树，不抛错', () => {
    expect(buildLayerTree([], [])).toEqual([])
    expect(buildLayerTree(null, null)).toEqual([])
  })

  it('图层默认不可见', () => {
    const tree = buildLayerTree(catalogs, layers)
    const layerNode = tree[0].children.find((c) => c.nodeType === 'layer')
    expect(layerNode.visible).toBe(false)
  })
})

describe('layerCatalog: pickServiceUrl', () => {
  it('取数组里第一个非空字符串', () => {
    expect(pickServiceUrl(['', '  ', '/tilejson/a.json'])).toBe('/tilejson/a.json')
  })

  it('兼容 { urls: [...] } 结构', () => {
    expect(pickServiceUrl({ urls: ['/x'] })).toBe('/x')
  })

  it('没有可用地址返回空串', () => {
    expect(pickServiceUrl([])).toBe('')
    expect(pickServiceUrl(null)).toBe('')
    expect(pickServiceUrl({})).toBe('')
    expect(pickServiceUrl([1, null])).toBe('')
  })
})

describe('layerCatalog: isLayerOnMap', () => {
  it('Map 里有该 layerId 才为真', () => {
    const map = new Map([[1, ['a']]])
    expect(isLayerOnMap(map, 1)).toBe(true)
    expect(isLayerOnMap(map, 2)).toBe(false)
    expect(isLayerOnMap(null, 1)).toBe(false)
  })
})
