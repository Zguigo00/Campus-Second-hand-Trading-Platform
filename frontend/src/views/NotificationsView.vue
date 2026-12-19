<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  NOTIFICATION_TYPE_LABELS,
  listNotificationsApi,
  markAllNotificationsReadApi,
  markNotificationReadApi,
  type NotificationItem
} from '@/api/notifications'
import { useRealtimeStore } from '@/stores/realtime'
import { formatDateTime } from './orderActions'

const router = useRouter()
const realtime = useRealtimeStore()

const loading = ref(false)
const unreadOnly = ref(false)
const page = ref(1)
const size = 20
const total = ref(0)
const notifications = ref<NotificationItem[]>([])

let loadSeq = 0
let unsubscribeNotif: (() => void) | null = null

async function loadNotifications() {
  const seq = ++loadSeq
  loading.value = true
  try {
    const res = await listNotificationsApi({ unreadOnly: unreadOnly.value, page: page.value, size })
    if (seq !== loadSeq) return
    notifications.value = res.records
    total.value = res.total
  } catch (err: unknown) {
    if (seq !== loadSeq) return
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '加载通知失败')
  } finally {
    if (seq === loadSeq) {
      loading.value = false
    }
  }
}

function handleFilterChange() {
  page.value = 1
  void loadNotifications()
}

async function handleMarkRead(item: NotificationItem) {
  if (item.read) return
  try {
    await markNotificationReadApi(item.id)
    item.read = true
    if (unreadOnly.value) {
      notifications.value = notifications.value.filter((n) => n.id !== item.id)
      total.value = Math.max(0, total.value - 1)
    }
    void realtime.refreshUnreadCounts()
  } catch (err: unknown) {
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '操作失败')
  }
}

async function handleMarkAllRead() {
  try {
    await markAllNotificationsReadApi()
    ElMessage.success('已全部标为已读')
    void realtime.refreshUnreadCounts()
    await loadNotifications()
  } catch (err: unknown) {
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '操作失败')
  }
}

async function handleOpenTarget(item: NotificationItem) {
  if (!item.read) {
    await handleMarkRead(item)
  }
  if (item.refType === 'ORDER' && item.refId) {
    router.push({ name: 'order-detail', params: { id: item.refId } })
  } else if (item.refType === 'ITEM' && item.refId) {
    router.push({ name: 'item-detail', params: { id: item.refId } })
  }
}

onMounted(() => {
  unsubscribeNotif = realtime.onNotification((incoming) => {
    if (page.value === 1 && !notifications.value.some((n) => n.id === incoming.id)) {
      notifications.value.unshift(incoming)
      total.value += 1
    }
  })
  void loadNotifications()
})

onUnmounted(() => {
  unsubscribeNotif?.()
  unsubscribeNotif = null
})
</script>

<template>
  <el-card shadow="never">
    <div class="header-bar">
      <div>
        <h2 class="title">站内通知中心</h2>
        <span class="subtitle">订单状态变更、留言回复与交易评价均在此独立推送，不打扰私聊记录</span>
      </div>
      <div class="header-actions">
        <el-radio-group v-model="unreadOnly" size="small" @change="handleFilterChange">
          <el-radio-button :value="false">全部通知</el-radio-button>
          <el-radio-button :value="true">仅看未读</el-radio-button>
        </el-radio-group>
        <el-button
          size="small"
          plain
          :disabled="realtime.unreadNotificationCount === 0 && !notifications.some((n) => !n.read)"
          @click="handleMarkAllRead"
        >
          全部标为已读
        </el-button>
      </div>
    </div>

    <div v-loading="loading" class="list-wrap">
      <el-empty v-if="!loading && notifications.length === 0" description="暂无通知消息" />

      <div
        v-for="item in notifications"
        :key="item.id"
        class="notif-row"
        :class="{ unread: !item.read }"
      >
        <div class="notif-main">
          <div class="notif-title-line">
            <span v-if="!item.read" class="unread-dot" />
            <el-tag size="small" effect="plain">
              {{ NOTIFICATION_TYPE_LABELS[item.type] || item.type }}
            </el-tag>
            <strong class="notif-title">{{ item.title }}</strong>
            <span class="notif-time">{{ formatDateTime(item.createdAt) }}</span>
          </div>
          <p class="notif-content">{{ item.content }}</p>
        </div>

        <div class="notif-actions">
          <el-button
            v-if="item.refId && (item.refType === 'ORDER' || item.refType === 'ITEM')"
            size="small"
            type="primary"
            plain
            @click="handleOpenTarget(item)"
          >
            查看详情
          </el-button>
          <el-button v-if="!item.read" size="small" text @click="handleMarkRead(item)">
            标为已读
          </el-button>
        </div>
      </div>
    </div>

    <div v-if="total > size" class="pager">
      <el-pagination
        v-model:current-page="page"
        :page-size="size"
        :total="total"
        layout="prev, pager, next"
        @current-change="loadNotifications"
      />
    </div>
  </el-card>
</template>

<style scoped>
.header-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 16px;
}
.title {
  margin: 0;
  font-size: 20px;
}
.subtitle {
  font-size: 12px;
  color: var(--campus-muted);
}
.header-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}
.list-wrap {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.notif-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  padding: 15px 18px;
  border: 1px solid var(--campus-border);
  border-radius: var(--campus-radius-md);
  background: #ffffff;
  transition: border-color 0.15s ease;
}
.notif-row.unread {
  background: #fafafa;
  border-color: var(--campus-border-strong);
}
.notif-main {
  flex: 1;
  min-width: 0;
}
.notif-title-line {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.unread-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #ef4444;
  display: inline-block;
}
.notif-title {
  font-size: 14px;
  color: var(--campus-ink);
}
.notif-time {
  margin-left: auto;
  font-size: 12px;
  color: var(--campus-muted);
}
.notif-content {
  margin: 6px 0 0;
  font-size: 13px;
  color: #475569;
  line-height: 1.5;
}
.notif-actions {
  display: flex;
  gap: 6px;
  flex-shrink: 0;
}
.pager {
  margin-top: 16px;
  display: flex;
  justify-content: center;
}
</style>
