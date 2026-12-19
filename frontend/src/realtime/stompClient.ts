import { Client, type IMessage } from '@stomp/stompjs'
import type { ChatMessage } from '@/api/chat'
import type { NotificationItem } from '@/api/notifications'

export function buildStompBrokerUrl(apiBaseUrl: string, fallbackOrigin: string): string {
  const trimmed = (apiBaseUrl || '').trim().replace(/\/+$/, '')
  const origin = trimmed || fallbackOrigin.trim().replace(/\/+$/, '')
  const wsBase = origin.replace(/^https:\/\//i, 'wss://').replace(/^http:\/\//i, 'ws://')
  return `${wsBase}/ws`
}

export interface RealtimeStompOptions {
  brokerUrl: string
  getAccessToken: () => string | null
  onConnected?: () => void
  onDisconnected?: () => void
  onNotification: (item: NotificationItem) => void
  onChatMessage: (message: ChatMessage) => void
  onAuthError?: () => void
}

export function createRealtimeStompClient(options: RealtimeStompOptions): Client {
  const client = new Client({
    brokerURL: options.brokerUrl,
    reconnectDelay: 5000,
    heartbeatIncoming: 15000,
    heartbeatOutgoing: 15000,
    beforeConnect: () => {
      const token = options.getAccessToken()
      if (!token) {
        void client.deactivate()
        return
      }
      client.connectHeaders = {
        Authorization: `Bearer ${token}`
      }
    },
    onConnect: () => {
      client.subscribe('/user/queue/notifications', (frame: IMessage) => {
        try {
          const parsed = JSON.parse(frame.body) as NotificationItem
          options.onNotification(parsed)
        } catch {
          // Ignore malformed frames
        }
      })
      client.subscribe('/user/queue/chat', (frame: IMessage) => {
        try {
          const parsed = JSON.parse(frame.body) as ChatMessage
          options.onChatMessage(parsed)
        } catch {
          // Ignore malformed frames
        }
      })
      options.onConnected?.()
    },
    onWebSocketClose: () => {
      options.onDisconnected?.()
    },
    onStompError: (frame) => {
      const message = frame.headers['message'] || frame.body || ''
      if (
        message.includes('JWT') ||
        message.includes('Bearer') ||
        message.includes('Revoked') ||
        message.includes('Unauthenticated')
      ) {
        options.onAuthError?.()
      }
    }
  })

  return client
}
