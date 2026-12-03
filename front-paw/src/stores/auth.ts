import { defineStore } from 'pinia'
import { login as loginApi, logout as logoutApi } from '../api/auth'
import { TOKEN_KEY } from '../api/http'

export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: localStorage.getItem(TOKEN_KEY) || '',
    username: localStorage.getItem('front-paw-username') || '',
    nickname: localStorage.getItem('front-paw-nickname') || '',
  }),
  getters: {
    isLoggedIn: (state) => !!state.token,
  },
  actions: {
    async login(username: string, password: string) {
      const result = await loginApi(username, password)
      this.token = result.token
      this.username = result.username
      this.nickname = result.nickname || result.username
      localStorage.setItem(TOKEN_KEY, result.token)
      localStorage.setItem('front-paw-username', result.username)
      localStorage.setItem('front-paw-nickname', this.nickname)
    },
    async logout() {
      try {
        await logoutApi()
      } catch {
        // 登出失败也继续清理本地状态
      }
      this.clear()
    },
    clear() {
      this.token = ''
      this.username = ''
      this.nickname = ''
      localStorage.removeItem(TOKEN_KEY)
      localStorage.removeItem('front-paw-username')
      localStorage.removeItem('front-paw-nickname')
    },
  },
})
