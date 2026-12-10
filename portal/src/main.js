import { createApp } from 'vue'

import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import zhCn from 'element-plus/es/locale/lang/zh-cn'

import App from './App.vue'
import router from './router'
import store from './store'
import './styles/index.scss'

// 路由守卫：门户只有登录态校验，不做菜单驱动
import './permission'

const app = createApp(App)

app.use(store)
app.use(router)
app.use(ElementPlus, { locale: zhCn })

/**
 * 图标不做全量注册。
 *
 * 管理端 ruoyi-ui 全量注册图标是为了兼容 80+ 个页面的零散用法；
 * 门户只有 6 个页面，用到的图标都在各组件里显式 import，
 * 全量注册只会把整套图标打进首屏包（实测首屏 js 会多出约 300KB）。
 */

app.mount('#app')

// 通知 index.html 移除首屏骨架
window.dispatchEvent(new Event('portal:ready'))
