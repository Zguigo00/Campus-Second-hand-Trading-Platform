import { http, type ApiResult } from './http'
import type { PageResult } from './items'

export interface ChatSession {
  id: number
  itemId: number
  itemTitle: string
  itemCoverUrl: string | null
  itemPrice: number | null
  buyerId: number
  sellerId: number
  counterpartyId: number
  counterpartyNickname: string
  counterpartyCreditScore: number | null
  lastMessagePreview: string | null
  lastMessageAt: string | null
  unreadCount: number
}

export interface ChatMessage {
  id: number
  sessionId: number
  senderId: number
  receiverId: number
  content: string
  read: boolean
  createdAt: string
}

export async function openChatSessionApi(itemId: number): Promise<ChatSession> {
  const { data } = await http.post<ApiResult<ChatSession>>('/api/chat/sessions', { itemId })
  return data.data
}

export async function listChatSessionsApi(): Promise<ChatSession[]> {
  const { data } = await http.get<ApiResult<ChatSession[]>>('/api/chat/sessions')
  return data.data
}

export async function fetchUnreadChatCountApi(): Promise<number> {
  const { data } = await http.get<ApiResult<{ unreadCount: number }>>('/api/chat/unread-count')
  return data.data.unreadCount
}

export async function listChatMessagesApi(
  sessionId: number,
  page = 1,
  size = 50
): Promise<PageResult<ChatMessage>> {
  const { data } = await http.get<ApiResult<PageResult<ChatMessage>>>(
    `/api/chat/sessions/${sessionId}/messages`,
    { params: { page, size } }
  )
  return data.data
}

export async function sendChatMessageApi(sessionId: number, content: string): Promise<ChatMessage> {
  const { data } = await http.post<ApiResult<ChatMessage>>(
    `/api/chat/sessions/${sessionId}/messages`,
    { content }
  )
  return data.data
}

export async function markChatSessionReadApi(sessionId: number): Promise<void> {
  await http.post(`/api/chat/sessions/${sessionId}/read`)
}
