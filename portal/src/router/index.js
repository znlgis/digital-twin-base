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
        path: 'threeD',
        name: 'PortalThreeD',
        component: () => import('@/views/threeD/index.vue'),
        meta: { title: '三维浏览' }
      },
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
