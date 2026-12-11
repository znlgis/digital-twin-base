/**
 * 管理端图层/目录排序的纯逻辑。
 *
 * <p>为什么抽出来：这段逻辑是「管理端改顺序 → 门户生效」这条链路的唯一计算环节。
 * 内联在页面里只能靠人工点，而它错了的表现是「点了 ↑↓ 但门户顺序没变」——
 * 界面有反馈、接口也返回成功，只是提交的 sortOrders 不对。抽出后可直接单测边界。</p>
 */

/**
 * 数组内移动一个元素。
 *
 * @param {Array} list 原数组（不修改）
 * @param {number} from 当前下标
 * @param {number} delta 移动步数（-1 上移，+1 下移）
 * @returns {Array|null} 新数组；越界或无变化时返回 null
 *
 * <p>越界返回 null 而不是「原样副本」：调用方据此直接跳过请求，
 * 不必再比较数组内容判断「这次点击到底有没有移动」。</p>
 */
export function moveItem(list, from, delta) {
  const to = from + delta
  if (from < 0 || from >= list.length || to < 0 || to >= list.length) return null
  const arr = [...list]
  const [moved] = arr.splice(from, 1)
  arr.splice(to, 0, moved)
  return arr
}

/**
 * 由列表生成批量排序请求体。
 *
 * <p>排序值必须是从 0 开始的连续下标：后端用 unnest 批量更新，
 * 若沿用旧值（如 [3,5,7]）会出现「拖了但下次拖拽换算错位」。</p>
 *
 * @param {Array} list 已按最终顺序排好的列表
 * @param {string} idKey 主键字段名（layerId / catalogId）
 * @returns {{ids: Array<number>, sortOrders: Array<number>}} 排序请求体
 */
export function sortPayload(list, idKey) {
  const ids = []
  const sortOrders = []
  for (let i = 0; i < list.length; i++) {
    ids.push(list[i][idKey])
    sortOrders.push(i)
  }
  return { ids, sortOrders }
}

/**
 * 取同一父目录下的节点（保持显示顺序）。
 *
 * <p>目录树是嵌套结构，拖拽只应在同级内调整；找到父节点后返回它的 children。
 * 找不到父节点（parentId 指向已删目录或根）时返回根层。</p>
 *
 * @param {Array} nodes 根节点数组
 * @param {number} parentId 父目录 ID（0 表示根层）
 * @returns {Array} 同级节点
 */
export function collectSiblings(nodes, parentId) {
  if (!parentId) return nodes || []
  const walk = (list) => {
    for (const n of list || []) {
      if (n.catalogId === parentId) return n.children || []
      const found = walk(n.children)
      if (found && found.length) return found
    }
    return null
  }
  return walk(nodes) || []
}
