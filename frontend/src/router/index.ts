import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import MainLayout from '@/layouts/MainLayout.vue'
import HomeView from '@/views/HomeView.vue'
import LoginView from '@/views/LoginView.vue'
import RegisterView from '@/views/RegisterView.vue'
import ProfileView from '@/views/ProfileView.vue'
import ItemDetailView from '@/views/ItemDetailView.vue'
import PublishItemView from '@/views/PublishItemView.vue'
import MyItemsView from '@/views/MyItemsView.vue'
import MyOrdersView from '@/views/MyOrdersView.vue'
import OrderDetailView from '@/views/OrderDetailView.vue'
import ChatView from '@/views/ChatView.vue'
import NotificationsView from '@/views/NotificationsView.vue'
import AdminConsoleView from '@/views/AdminConsoleView.vue'
import { evaluateAdminAccess } from '@/views/adminGuard'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/',
      component: MainLayout,
      children: [
        { path: '', name: 'home', component: HomeView },
        { path: 'items/:id', name: 'item-detail', component: ItemDetailView },
        { path: 'publish', name: 'publish', component: PublishItemView, meta: { requiresAuth: true } },
        { path: 'items/:id/edit', name: 'item-edit', component: PublishItemView, meta: { requiresAuth: true } },
        { path: 'me/items', name: 'my-items', component: MyItemsView, meta: { requiresAuth: true } },
        { path: 'orders', name: 'orders', component: MyOrdersView, meta: { requiresAuth: true } },
        { path: 'orders/:id', name: 'order-detail', component: OrderDetailView, meta: { requiresAuth: true } },
        { path: 'chat', name: 'chat', component: ChatView, meta: { requiresAuth: true } },
        { path: 'notifications', name: 'notifications', component: NotificationsView, meta: { requiresAuth: true } },
        { path: 'admin', name: 'admin', component: AdminConsoleView, meta: { requiresAuth: true, requiresAdmin: true } },
        { path: 'login', name: 'login', component: LoginView },
        { path: 'register', name: 'register', component: RegisterView },
        {
          path: 'me',
          name: 'profile',
          component: ProfileView,
          meta: { requiresAuth: true }
        }
      ]
    }
  ]
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  if (auth.isAuthenticated && !auth.user) {
    await auth.loadProfile()
  }
  if (to.meta.requiresAdmin) {
    const decision = evaluateAdminAccess(auth.isAuthenticated, auth.user?.role)
    if (decision === 'LOGIN') {
      return { name: 'login', query: { redirect: to.fullPath } }
    }
    if (decision === 'FORBIDDEN') {
      ElMessage.warning('需要管理员权限才能访问治理后台')
      return { name: 'home' }
    }
  }
  if (to.meta.requiresAuth && !auth.isAuthenticated) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  return true
})

export default router
