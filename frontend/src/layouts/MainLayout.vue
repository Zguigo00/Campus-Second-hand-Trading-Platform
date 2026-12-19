<script setup lang="ts">
import { computed, onUnmounted, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElNotification } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { useRealtimeStore } from '@/stores/realtime'

const router = useRouter()
const auth = useAuthStore()
const realtime = useRealtimeStore()

const userInitial = computed(() => {
  const name = auth.user?.nickname?.trim()
  return name ? name.charAt(0).toUpperCase() : '我'
})

const unsubscribeNotif = realtime.onNotification((item) => {
  ElNotification({
    title: item.title,
    message: item.content,
    type: 'info',
    duration: 5000,
    onClick: () => {
      if (item.refType === 'ORDER' && item.refId) {
        router.push({ name: 'order-detail', params: { id: item.refId } })
      } else if (item.refType === 'ITEM' && item.refId) {
        router.push({ name: 'item-detail', params: { id: item.refId } })
      } else {
        router.push({ name: 'notifications' })
      }
    }
  })
})

watch(
  () => [auth.isAuthenticated, auth.user?.id] as const,
  ([loggedIn, userId]) => {
    if (!loggedIn) {
      realtime.disconnect()
      return
    }
    if (!userId) {
      void auth.loadProfile()
      return
    }
    realtime.connect()
  },
  { immediate: true }
)

onUnmounted(() => {
  unsubscribeNotif()
  realtime.disconnect()
})

async function handleLogout() {
  realtime.disconnect()
  await auth.logout()
  ElMessage.success('已安全退出登录')
  router.push({ name: 'home' })
}
</script>

<template>
  <div class="layout-shell">
    <header class="top-nav">
      <div class="nav-inner">
        <router-link to="/" class="brand">
          <span class="brand-mark" aria-hidden="true">
            <svg width="15" height="15" viewBox="0 0 16 16" fill="none">
              <rect x="2" y="2" width="5.5" height="5.5" rx="1.5" fill="currentColor" />
              <rect x="8.5" y="2" width="5.5" height="5.5" rx="1.5" fill="currentColor" opacity="0.45" />
              <rect x="2" y="8.5" width="5.5" height="5.5" rx="1.5" fill="currentColor" opacity="0.45" />
              <rect x="8.5" y="8.5" width="5.5" height="5.5" rx="1.5" fill="currentColor" />
            </svg>
          </span>
          <span class="brand-title">学院闲置</span>
        </router-link>

        <nav class="nav-links">
          <router-link to="/" exact-active-class="is-active" class="nav-item">广场</router-link>
          <template v-if="auth.isAuthenticated">
            <router-link to="/me/items" active-class="is-active" class="nav-item">闲置</router-link>
            <router-link to="/orders" active-class="is-active" class="nav-item">订单</router-link>
            <router-link to="/chat" active-class="is-active" class="nav-item">
              <el-badge :value="realtime.unreadChatCount" :hidden="realtime.unreadChatCount <= 0" :max="99">
                私聊
              </el-badge>
            </router-link>
            <router-link to="/notifications" active-class="is-active" class="nav-item">
              <el-badge
                :value="realtime.unreadNotificationCount"
                :hidden="realtime.unreadNotificationCount <= 0"
                :max="99"
              >
                通知
              </el-badge>
            </router-link>
            <router-link v-if="auth.isAdmin" to="/admin" active-class="is-active" class="nav-item">
              治理
            </router-link>
          </template>
        </nav>

        <div class="nav-right">
          <template v-if="auth.isAuthenticated">
            <button type="button" class="publish-pill" @click="router.push({ name: 'publish' })">
              + 发布
            </button>
            <router-link to="/me" class="user-chip" active-class="is-active">
              <span class="avatar-dot">{{ userInitial }}</span>
              <span class="user-name">{{ auth.user?.nickname || '我' }}</span>
            </router-link>
            <button type="button" class="ghost-btn" @click="handleLogout">退出</button>
          </template>
          <template v-else>
            <button type="button" class="ghost-btn" @click="router.push({ name: 'login' })">登录</button>
            <button type="button" class="publish-pill" @click="router.push({ name: 'register' })">注册</button>
          </template>
        </div>
      </div>
    </header>

    <main class="page-container">
      <router-view />
    </main>

    <footer class="site-footer">
      <div class="footer-inner">
        <span>学院二手交易平台</span>
        <span class="footer-dot">·</span>
        <span>线上锁单 · 校内自提当面验货</span>
      </div>
    </footer>
  </div>
</template>

<style scoped>
.layout-shell {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
}
.top-nav {
  background: rgba(255, 255, 255, 0.86);
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
  border-bottom: 1px solid var(--campus-border);
  position: sticky;
  top: 0;
  z-index: 30;
}
.nav-inner {
  max-width: 1120px;
  height: 62px;
  margin: 0 auto;
  padding: 0 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}
.brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  text-decoration: none;
  color: var(--campus-ink);
  flex-shrink: 0;
}
.brand-mark {
  width: 30px;
  height: 30px;
  border-radius: 9px;
  background: var(--campus-primary);
  color: #ffffff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.brand-title {
  font-size: 15px;
  font-weight: 700;
  letter-spacing: -0.01em;
}
.nav-links {
  display: flex;
  align-items: center;
  gap: 4px;
  overflow-x: auto;
}
.nav-item {
  text-decoration: none;
  color: var(--campus-muted);
  font-size: 14px;
  font-weight: 500;
  padding: 6px 12px;
  border-radius: 999px;
  white-space: nowrap;
  transition: color 0.15s ease, background-color 0.15s ease;
}
.nav-item:hover {
  color: var(--campus-ink);
  background: var(--campus-subtle);
}
.nav-item.is-active {
  color: var(--campus-ink);
  background: var(--campus-subtle);
  font-weight: 600;
}
.nav-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}
.publish-pill {
  height: 34px;
  padding: 0 14px;
  border: none;
  border-radius: 999px;
  background: var(--campus-primary);
  color: #ffffff;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.15s ease, transform 0.15s ease;
}
.publish-pill:hover {
  background: var(--campus-primary-hover);
}
.user-chip {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 4px 10px 4px 4px;
  border-radius: 999px;
  text-decoration: none;
  color: var(--campus-ink);
  font-size: 13px;
  font-weight: 500;
  transition: background-color 0.15s ease;
}
.user-chip:hover,
.user-chip.is-active {
  background: var(--campus-subtle);
}
.avatar-dot {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  background: #e4e4e7;
  color: var(--campus-ink);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 600;
}
.user-name {
  max-width: 84px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ghost-btn {
  height: 32px;
  padding: 0 10px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: var(--campus-muted);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: color 0.15s ease, background-color 0.15s ease;
}
.ghost-btn:hover {
  color: var(--campus-ink);
  background: var(--campus-subtle);
}
.page-container {
  flex: 1;
  width: 100%;
}
.site-footer {
  border-top: 1px solid var(--campus-border);
  background: #ffffff;
}
.footer-inner {
  max-width: 1120px;
  margin: 0 auto;
  padding: 18px 24px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  font-size: 12px;
  color: var(--campus-muted);
}
.footer-dot {
  opacity: 0.45;
}
@media (max-width: 768px) {
  .nav-inner {
    padding: 0 14px;
    gap: 8px;
  }
  .brand-title,
  .user-name {
    display: none;
  }
  .nav-item {
    padding: 5px 9px;
    font-size: 13px;
  }
}
</style>
