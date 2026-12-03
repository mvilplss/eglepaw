import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '../stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('../views/LoginView.vue'),
    },
    {
      path: '/',
      component: () => import('../layout/AdminLayout.vue'),
      redirect: '/tokens',
      children: [
        {
          path: 'tokens',
          name: 'tokens',
          component: () => import('../views/TokenView.vue'),
          meta: { title: '令牌管理' },
        },
        {
          path: 'devices',
          name: 'devices',
          component: () => import('../views/DeviceView.vue'),
          meta: { title: '设备管理' },
        },
        {
          path: 'debug',
          name: 'debug',
          component: () => import('../views/ApiDebugView.vue'),
          meta: { title: '接口调试' },
        },
        {
          path: 'wecom',
          name: 'wecom',
          component: () => import('../views/WecomView.vue'),
          meta: { title: '企微自动化' },
        },
      ],
    },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

router.beforeEach((to) => {
  const auth = useAuthStore()
  if (to.name !== 'login' && !auth.isLoggedIn) {
    return { name: 'login' }
  }
  if (to.name === 'login' && auth.isLoggedIn) {
    return { path: '/' }
  }
})

export default router
