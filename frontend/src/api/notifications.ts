import { http, type ApiResult } from './http'
import type { PageResult } from './items'

export type NotificationType =
  | 'ORDER_CREATED'
  | 'ORDER_CONFIRMED'
  | 'ORDER_CANCELLED'
  | 'ORDER_COMPLETED'
  | 'ORDER_CANCEL_REQUESTED'
  | 'ORDER_REVIEWED'
  | 'ITEM_COMMENT'
  | 'SYSTEM'

export const NOTIFICATION_TYPE_LABELS: Record<NotificationType, string> = {
  ORDER_CREATED: '新预订订单',
  ORDER_CONFIRMED: '卖家已接单',
  ORDER_CANCELLED: '订单已取消',
  ORDER_COMPLETED: '交易已完成',
  ORDER_CANCEL_REQUESTED: '协商取消申请',
  ORDER_REVIEWED: '收到新评价',
  ITEM_COMMENT: '商品留言回复',
  SYSTEM: '系统通知'
}

export interface NotificationItem {
  id: number
  type: NotificationType
  title: string
  content: string
  refType: string | null
  refId: number | null
  read: boolean
  createdAt: string
}

export async function listNotificationsApi(params: {
  unreadOnly?: boolean
  page?: number
  size?: number
}): Promise<PageResult<NotificationItem>> {
  const { data } = await http.get<ApiResult<PageResult<NotificationItem>>>('/api/notifications', {
    params: {
      unreadOnly: params.unreadOnly ?? false,
      page: params.page ?? 1,
      size: params.size ?? 20
    }
  })
  return data.data
}

export async function fetchUnreadNotificationCountApi(): Promise<number> {
  const { data } = await http.get<ApiResult<{ unreadCount: number }>>(
    '/api/notifications/unread-count'
  )
  return data.data.unreadCount
}

export async function markNotificationReadApi(id: number): Promise<void> {
  await http.post(`/api/notifications/${id}/read`)
}

export async function markAllNotificationsReadApi(): Promise<void> {
  await http.post('/api/notifications/read-all')
}
