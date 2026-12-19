<script setup lang="ts">
import { onUnmounted, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElNotification } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { useRealtimeStore } from '@/stores/realtime'

const router = useRouter()
const auth = useAuthStore()
const realtime = useRealtimeStore()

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
          <span class="brand-badge">学院二手</span>
          <span class="brand-title">校内闲置面交平台</span>
        </router-link>

        <nav class="nav-actions">
          <router-link to="/" class="nav-link">闲置广场</router-link>
          <template v-if="auth.isAuthenticated">
            <el-button size="small" type="primary" @click="router.push({ name: 'publish' })">
              发布闲置
            </el-button>
            <router-link to="/me/items" class="nav-link">我的闲置</router-link>
            <router-link to="/orders" class="nav-link">我的订单</router-link>
            <router-link to="/chat" class="nav-link">
              <el-badge :value="realtime.unreadChatCount" :hidden="realtime.unreadChatCount <= 0" :max="99">
                私聊
              </el-badge>
            </router-link>
            <router-link to="/notifications" class="nav-link">
              <el-badge
                :value="realtime.unreadNotificationCount"
                :hidden="realtime.unreadNotificationCount <= 0"
                :max="99"
              >
                通知
              </el-badge>
            </router-link>
            <router-link v-if="auth.isAdmin" to="/admin" class="nav-link admin-link">
              治理后台
            </router-link>
            <router-link to="/me" class="nav-link">
              {{ auth.user?.nickname || '个人中心' }}
            </router-link>
            <el-button size="small" plain @click="handleLogout">退出</el-button>
          </template>
          <template v-else>
            <el-button size="small" @click="router.push({ name: 'login' })">登录</el-button>
            <el-button size="small" type="primary" @click="router.push({ name: 'register' })">
              注册
            </el-button>
          </template>
        </nav>
      </div>
    </header>

    <main class="page-container">
      <router-view />
    </main>
  </div>
</template>

<style scoped>
.layout-shell {
  min-height: 100vh;
}
.top-nav {
  background: var(--campus-surface);
  border-bottom: 1px solid var(--campus-border);
  position: sticky;
  top: 0;
  z-index: 20;
}
.nav-inner {
  max-width: 1120px;
  margin: 0 auto;
  padding: 12px 16px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}
.brand {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  text-decoration: none;
  color: var(--campus-ink);
  font-weight: 700;
}
.brand-badge {
  background: var(--campus-primary);
  color: #fff;
  padding: 3px 8px;
  border-radius: 6px;
  font-size: 13px;
}
.brand-title {
  font-size: 16px;
}
.nav-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}
.nav-link {
  text-decoration: none;
  color: var(--campus-ink);
  font-size: 14px;
}
.nav-link:hover {
  color: var(--campus-primary);
}
</style>
