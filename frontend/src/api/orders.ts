import type { AxiosInstance } from 'axios'
import { http, type ApiResult } from './http'
import type { PageResult } from './items'

export type OrderStatus = 'PENDING_CONFIRM' | 'MEETUP_PENDING' | 'COMPLETED' | 'CANCELLED'
export type OrderRole = 'BUYER' | 'SELLER'

export const ORDER_STATUS_LABELS: Record<OrderStatus, string> = {
  PENDING_CONFIRM: '待卖家接单',
  MEETUP_PENDING: '待线下面交',
  COMPLETED: '已完成',
  CANCELLED: '已取消'
}

export interface IdempotencyTokenPayload {
  token: string
  expiresInSeconds: number
}

export interface CreateOrderPayload {
  itemId: number
  quantity: number
  pickupPointId?: number | null
  pickupLocation?: string | null
  meetupTimeNote?: string | null
}

export interface OrderSummary {
  id: number
  orderNo: string
  itemId: number
  itemTitle: string
  itemCoverUrl: string | null
  buyerId: number
  buyerNickname: string
  sellerId: number
  sellerNickname: string
  quantity: number
  unitPrice: number
  totalPrice: number
  status: OrderStatus
  pickupPointId: number | null
  pickupLocation: string | null
  pickupPointName: string
  confirmExpireAt: string
  meetupExpireAt: string | null
  cancelRequestedBy: number | null
  createdAt: string
}

export interface OrderDetail extends OrderSummary {
  buyerCreditScore: number
  sellerCreditScore: number
  meetupTimeNote: string | null
  cancelReason: string | null
  cancelRequestedAt: string | null
  completedAt: string | null
  cancelledAt: string | null
}

export async function issueIdempotencyTokenApi(
  client: AxiosInstance = http
): Promise<IdempotencyTokenPayload> {
  const { data } = await client.post<ApiResult<IdempotencyTokenPayload>>('/api/orders/idempotency-token')
  return data.data
}

export async function createOrderApi(
  payload: CreateOrderPayload,
  idempotencyKey: string,
  client: AxiosInstance = http
): Promise<OrderDetail> {
  const { data } = await client.post<ApiResult<OrderDetail>>('/api/orders', payload, {
    headers: {
      'Idempotency-Key': idempotencyKey
    }
  })
  return data.data
}

export async function listMyOrdersApi(params: {
  role: OrderRole
  status?: OrderStatus | ''
  page?: number
  size?: number
}): Promise<PageResult<OrderSummary>> {
  const cleanParams: Record<string, string | number> = {
    role: params.role,
    page: params.page ?? 1,
    size: params.size ?? 10
  }
  if (params.status) {
    cleanParams.status = params.status
  }
  const { data } = await http.get<ApiResult<PageResult<OrderSummary>>>('/api/orders', {
    params: cleanParams
  })
  return data.data
}

export async function fetchOrderDetailApi(id: number): Promise<OrderDetail> {
  const { data } = await http.get<ApiResult<OrderDetail>>(`/api/orders/${id}`)
  return data.data
}

export async function confirmOrderApi(
  id: number,
  payload: { pickupPointId?: number | null; pickupLocation?: string | null; meetupTimeNote?: string | null }
): Promise<OrderDetail> {
  const { data } = await http.post<ApiResult<OrderDetail>>(`/api/orders/${id}/confirm`, payload)
  return data.data
}

export async function cancelPendingOrderApi(id: number, reason?: string): Promise<OrderDetail> {
  const { data } = await http.post<ApiResult<OrderDetail>>(`/api/orders/${id}/cancel`, {
    reason: reason || null
  })
  return data.data
}

export async function rejectPendingOrderApi(id: number, reason?: string): Promise<OrderDetail> {
  const { data } = await http.post<ApiResult<OrderDetail>>(`/api/orders/${id}/reject`, {
    reason: reason || null
  })
  return data.data
}

export async function completeOrderApi(id: number): Promise<OrderDetail> {
  const { data } = await http.post<ApiResult<OrderDetail>>(`/api/orders/${id}/complete`)
  return data.data
}

export async function requestCancelOrderApi(id: number, reason: string): Promise<OrderDetail> {
  const { data } = await http.post<ApiResult<OrderDetail>>(`/api/orders/${id}/cancel-request`, {
    reason
  })
  return data.data
}

export async function approveCancelOrderApi(id: number): Promise<OrderDetail> {
  const { data } = await http.post<ApiResult<OrderDetail>>(`/api/orders/${id}/cancel-approve`)
  return data.data
}

export async function rejectCancelOrderApi(id: number): Promise<OrderDetail> {
  const { data } = await http.post<ApiResult<OrderDetail>>(`/api/orders/${id}/cancel-reject`)
  return data.data
}
