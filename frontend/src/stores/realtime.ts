import { ref } from 'vue'
import { defineStore } from 'pinia'
import type { Client } from '@stomp/stompjs'
import { fetchUnreadChatCountApi, type ChatMessage } from '@/api/chat'
import { browserTokenStorage } from '@/api/http'
import { fetchUnreadNotificationCountApi, type NotificationItem } from '@/api/notifications'
import { buildStompBrokerUrl, createRealtimeStompClient } from '@/realtime/stompClient'
import { useAuthStore } from '@/stores/auth'

type ChatMessageListener = (message: ChatMessage) => void
type NotificationListener = (notification: NotificationItem) => void

export const useRealtimeStore = defineStore('realtime', () => {
  const unreadNotificationCount = ref(0)
  const unreadChatCount = ref(0)
  const connected = ref(false)
  const activeChatSessionId = ref<number | null>(null)

  let stompClient: Client | null = null
  let refreshSeq = 0

  const chatListeners = new Set<ChatMessageListener>()
  const notificationListeners = new Set<NotificationListener>()

  async function refreshUnreadCounts() {
    const auth = useAuthStore()
    if (!auth.isAuthenticated) {
      unreadNotificationCount.value = 0
      unreadChatCount.value = 0
      return
    }
    const seq = ++refreshSeq
    try {
      const [notifCount, chatCount] = await Promise.all([
        fetchUnreadNotificationCountApi(),
        fetchUnreadChatCountApi()
      ])
      if (seq !== refreshSeq) return
      unreadNotificationCount.value = notifCount
      unreadChatCount.value = chatCount
    } catch {
      // Ignore transient network errors; next reconnect or page visit will resync
    }
  }

  function connect() {
    const auth = useAuthStore()
    if (!auth.isAuthenticated) {
      disconnect()
      return
    }
    void refreshUnreadCounts()

    if (stompClient) {
      if (!stompClient.active) {
        stompClient.activate()
      }
      return
    }

    const origin = typeof window !== 'undefined' ? window.location.origin : 'http://localhost:5173'
    const brokerUrl = buildStompBrokerUrl(import.meta.env.VITE_API_BASE_URL || '', origin)

    stompClient = createRealtimeStompClient({
      brokerUrl,
      getAccessToken: () => browserTokenStorage.getAccessToken(),
      onConnected: () => {
        connected.value = true
        void refreshUnreadCounts()
      },
      onDisconnected: () => {
        connected.value = false
      },
      onNotification: (item) => {
        unreadNotificationCount.value += 1
        notificationListeners.forEach((fn) => fn(item))
      },
      onChatMessage: (message) => {
        const currentUserId = auth.user?.id
        if (
          currentUserId &&
          message.receiverId === currentUserId &&
          activeChatSessionId.value !== message.sessionId
        ) {
          unreadChatCount.value += 1
        }
        chatListeners.forEach((fn) => fn(message))
      },
      onAuthError: () => {
        // Trigger a silent HTTP call so axios interceptor refreshes rotated token if possible
        void refreshUnreadCounts()
      }
    })
    stompClient.activate()
  }

  function disconnect() {
    refreshSeq++
    connected.value = false
    unreadNotificationCount.value = 0
    unreadChatCount.value = 0
    activeChatSessionId.value = null
    if (stompClient) {
      const clientToStop = stompClient
      stompClient = null
      void clientToStop.deactivate()
    }
  }

  function onChatMessage(listener: ChatMessageListener): () => void {
    chatListeners.add(listener)
    return () => {
      chatListeners.delete(listener)
    }
  }

  function onNotification(listener: NotificationListener): () => void {
    notificationListeners.add(listener)
    return () => {
      notificationListeners.delete(listener)
    }
  }

  function setActiveChatSession(sessionId: number | null) {
    activeChatSessionId.value = sessionId
  }

  return {
    unreadNotificationCount,
    unreadChatCount,
    connected,
    activeChatSessionId,
    connect,
    disconnect,
    refreshUnreadCounts,
    onChatMessage,
    onNotification,
    setActiveChatSession
  }
})
