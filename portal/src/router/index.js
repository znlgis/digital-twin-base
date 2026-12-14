import { createWebHistory, createRouter } from 'vue-router'

/**
 * 门户路由。
 *
 * 与管理端最大的差异：**静态声明**，不读后端 sys_menu。
 * 门户只服务普通用户的一类工作流，菜单写死在前端才能真正做到「没有管理入口」；
 * 后端 @PreAuthorize 仍是最终防线（前端隐藏不等于不可访问）。
 *
 * 部署在 /portal/ 子路径，history base 与 vite base 保持一致。
 */
export const constantRoutes = [
  {
    path: '/login',
    component: () => import('@/views/login/index.vue'),
    meta: { title: '登录' }
  },
  {
    path: '/',
    component: () => import('@/layout/index.vue'),
    redirect: '/home',
    children: [
      {
        path: 'home',
        name: 'PortalHome',
        component: () => import('@/views/home/index.vue'),
        meta: { title: '首页' }
      },
      {
        // 二三维一体化地图：二维与三维在同一 iframe、同一图层栈里切换，
        // 不再有独立的「三维浏览」页面（旧路径 /threeD 重定向到这里）
        path: 'map',
        name: 'PortalMap',
        component: () => import('@/views/map/index.vue'),
        meta: { title: '地图' }
      },
      {
        path: 'search',
        name: 'PortalSearch',
        component: () => import('@/views/search/index.vue'),
        meta: { title: '空间检索' }
      },
      {
        // 协同标绘工作台：房间号由管理端房间页跳转带入（/portal/emg/room/{roomNo}）
        path: 'emg/room/:roomNo',
        name: 'EmgRoomWorkbench',
        component: () => import('@/views/emg/room/index.vue'),
        meta: { title: '协同标绘', keepAlive: false }
      },
      {
        // 方案详情与回放：只读视图，链接来自管理端方案页或共享通知
        path: 'emg/scheme/:schemeId',
        name: 'EmgSchemeView',
        component: () => import('@/views/emg/scheme/index.vue'),
        meta: { title: '方案回放' }
      },
      // 旧地址兼容：三维已并入一体化地图
      { path: 'threeD', redirect: '/map' },
      {
        path: 'profile',
        name: 'PortalProfile',
        component: () => import('@/views/profile/index.vue'),
        meta: { title: '个人中心' }
      }
    ]
  },
  {
    path: '/404',
    component: () => import('@/views/error/404.vue'),
    meta: { title: '页面不存在' }
  },
  { path: '/:pathMatch(.*)*', redirect: '/404' }
]

const router = createRouter({
  history: createWebHistory('/portal/'),
  routes: constantRoutes,
  scrollBehavior: () => ({ left: 0, top: 0 })
})

export default router