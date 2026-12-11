import { describe, expect, it } from 'vitest'
import { buildCatalogTree, collectLeafIds, treeCheckState } from '../../src/composables/useCatalogTree'

/**
 * 目录驱动图层树（管理端配置 → 门户展示）。
 *
 * 这是「管理端定制、门户呈现」的唯一桥接点，出错的表现是「管理端改了分组门户没反应」
 * 或「图层凭空消失」，都是配置类功能最容易被忽略又最难排查的故障，必须逐条钉住。
 */
function layer(id, name, catalogId, dimension = '2d') {
  return { id, name, catalogId, dimension, layerType: dimension === '3d' ? 'OSGB' : 'VECTOR' }
}

function catalog(id, name, children = []) {
  return { catalogId: id, catalogName: name, children }
}

describe('buildCatalogTree：管理端目录 → 门户图层树', () => {
  it('首节点固定是底图，且标为不可取消', () => {
    const tree = buildCatalogTree([], [], '底图')
    expect(tree[0]).toMatchObject({ id: 'basemap', isBasemap: true, leaf: true })
    expect(tree[0].label).toContain('默认显示')
  })

  it('按目录分组，顺序 = 后端返回图层顺序', () => {
    const tree = buildCatalogTree(
      [layer('2d:1', '图层A', 10), layer('2d:2', '图层B', 10)],
      [catalog(10, '基础地理')],
      '底图'
    )
    const group = tree.find((n) => n.catalogId === 10)
    expect(group.label).toBe('基础地理')
    expect(group.children.map((c) => c.label)).toEqual(['图层A', '图层B'])
  })

  it('支持多级嵌套：子目录排在图层之前', () => {
    const tree = buildCatalogTree(
      [layer('2d:1', '挂父目录', 10), layer('2d:2', '挂子目录', 11)],
      [catalog(10, '父', [catalog(11, '子')])],
      '底图'
    )
    const parent = tree.find((n) => n.catalogId === 10)
    expect(parent.children[0].catalogId).toBe(11)
    expect(parent.children[1].label).toBe('挂父目录')
  })

  it('父目录有图层、子目录为空：空子目录不出现，父目录直接显示图层', () => {
    const tree = buildCatalogTree(
      [layer('2d:1', '挂父目录', 10)],
      [catalog(10, '父', [catalog(11, '空子')])],
      '底图'
    )
    const parent = tree.find((n) => n.catalogId === 10)
    expect(parent.children).toHaveLength(1)
    expect(parent.children[0].label).toBe('挂父目录')
  })

  it('空目录不显示（避免门户出现空分组）', () => {
    const tree = buildCatalogTree([], [catalog(10, '空目录')], '底图')
    expect(tree).toHaveLength(1)
    expect(tree[0].id).toBe('basemap')
  })

  it('没有目录 / 目录已删除的图层归入「未分类」', () => {
    const tree = buildCatalogTree(
      [layer('2d:1', '孤儿图层', 999)],
      [catalog(10, '其它')],
      '底图'
    )
    const un = tree.find((n) => n.id === 'group:uncategorized')
    expect(un.children.map((c) => c.label)).toEqual(['孤儿图层'])
  })

  it('目录树为空时全部归入未分类，图层不会消失', () => {
    const tree = buildCatalogTree([layer('2d:1', 'A', 5), layer('t3d:2', 'B', 6, '3d')], [], '底图')
    const un = tree.find((n) => n.id === 'group:uncategorized')
    expect(un.children).toHaveLength(2)
    expect(tree.filter((n) => n.id !== 'basemap' && n.id !== 'group:uncategorized')).toHaveLength(0)
  })

  it('二维三维可同目录共存，维度靠徽标而非分组表达', () => {
    const tree = buildCatalogTree(
      [layer('2d:1', '矢量', 10), layer('t3d:2', '模型', 10, '3d')],
      [catalog(10, '混合目录')],
      '底图'
    )
    const group = tree.find((n) => n.catalogId === 10)
    expect(group.children.map((c) => c.dimension)).toEqual(['2d', '3d'])
  })

describe('collectLeafIds / treeCheckState：目录节点多选语义', () => {
  const tree = () => [
    { id: 'basemap', isBasemap: true, leaf: true },
    {
      id: 'catalog:1',
      label: '基础地理',
      children: [
        { id: '2d:1', leaf: true },
        { id: '2d:2', leaf: true },
        // 加载失败且未上图：不可勾，必须被排除（否则「全选」后会有点不动的项）
        { id: '2d:3', leaf: true, disabledForSelect: true }
      ]
    },
    {
      id: 'catalog:2',
      label: '专题数据',
      children: [
        {
          id: 'catalog:3',
          label: '地下管线',
          children: [{ id: '2d:4', leaf: true }]
        }
      ]
    }
  ]

  // 禁用规则属于选择状态机（useLayerSelection.isBlocked），以谓词传入
  const blocked = (n) => n.disabledForSelect === true

  it('收集目录子树里的可选图层 id，跳过底图与禁用节点', () => {
    expect(collectLeafIds(tree()[1], blocked)).toEqual(['2d:1', '2d:2'])
    expect(collectLeafIds(tree()[2], blocked)).toEqual(['2d:4'])
    expect(collectLeafIds(tree()[0], blocked)).toEqual([])
  })

  it('不传谓词时不过滤（保持纯收集语义，便于其它调用方复用）', () => {
    expect(collectLeafIds(tree()[1])).toEqual(['2d:1', '2d:2', '2d:3'])
  })

  it('父目录的收集结果包含嵌套子目录里的图层', () => {
    const parent = { id: 'root', children: [tree()[2]] }
    expect(collectLeafIds(parent)).toEqual(['2d:4'])
  })

  it('三态：全选 checked、部分 indeterminate、未选 unchecked', () => {
    const node = tree()[1]
    expect(treeCheckState(node, [], blocked)).toBe('unchecked')
    expect(treeCheckState(node, ['2d:1'], blocked)).toBe('indeterminate')
    expect(treeCheckState(node, ['2d:1', '2d:2'], blocked)).toBe('checked')
    // 禁用节点不计入分母：只选了可选的两个就算全选
    expect(treeCheckState(node, ['2d:1', '2d:2', '2d:3'], blocked)).toBe('checked')
  })

  it('空子树视为未选（不出现「空的全选」）', () => {
    expect(treeCheckState({ id: 'x', children: [] }, ['2d:1'])).toBe('unchecked')
  })
})
})