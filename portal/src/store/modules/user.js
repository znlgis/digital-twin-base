import { defineStore } from 'pinia'
import { login, logout, getInfo } from '@/api/login'
import { getToken, setToken, removeToken } from '@/utils/auth'

/**
 * 门户用户状态。
 *
 * 与管理端 store/modules/user.js 的差异：
 *   - 去掉路由动态注册与锁屏依赖（门户没有菜单、没有锁屏）；
 *   - roles / permissions 仍来自 /getInfo，用于按钮级控制（如导出按钮是否可见）。
 */
const useUserStore = defineStore(
  'portal-user',
  {
    state: () => ({
      token: getToken(),
      id: '',
      name: '',
      nickName: '',
      avatar: '',
      roles: [],
      permissions: []
    }),
    actions: {
      /**
       * 登录并写入令牌。
       *
       * @param {object} userInfo { username, password, code, uuid }
       * @returns {Promise<void>} 登录完成
       */
      login(userInfo) {
        const username = userInfo.username.trim()
        const password = userInfo.password
        const code = userInfo.code
        const uuid = userInfo.uuid
        return new Promise((resolve, reject) => {
          login(username, password, code, uuid).then(res => {
            setToken(res.token)
            this.token = res.token
            resolve()
          }).catch(error => {
            reject(error)
          })
        })
      },
      /**
       * 拉取当前用户信息与权限。
       *
       * @returns {Promise<object>} /getInfo 响应
       */
      getInfo() {
        return new Promise((resolve, reject) => {
          getInfo().then(res => {
            const user = res.user || {}
            this.id = user.userId
            this.name = user.userName
            this.nickName = user.nickName
            this.avatar = user.avatar || ''
            this.roles = res.roles && res.roles.length ? res.roles : ['ROLE_DEFAULT']
            this.permissions = res.permissions || []
            resolve(res)
          }).catch(error => {
            reject(error)
          })
        })
      },
      /**
       * 退出登录。
       *
       * @returns {Promise<void>} 退出完成
       */
      logOut() {
        return new Promise((resolve) => {
          logout(this.token).finally(() => {
            this.token = ''
            this.roles = []
            this.permissions = []
            removeToken()
            resolve()
          })
        })
      },
      /**
       * 登录态失效时本地清理（不发请求）。
       */
      resetState() {
        this.token = ''
        this.roles = []
        this.permissions = []
        removeToken()
      }
    }
  }
)

export default useUserStore
