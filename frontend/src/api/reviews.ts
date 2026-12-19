import { http, type ApiResult } from './http'
import type { PageResult } from './items'

export interface OrderReview {
  id: number
  orderId: number
  reviewerId: number
  reviewerNickname: string
  revieweeId: number
  revieweeNickname: string
  rating: number
  comment: string | null
  createdAt: string
}

export interface UserReputation {
  userId: number
  nickname: string
  creditScore: number
  positiveReviews: number
  totalReviews: number
  positiveRate: number
  reviews: PageResult<OrderReview>
}

export async function createOrderReviewApi(
  orderId: number,
  payload: { rating: number; comment?: string | null }
): Promise<OrderReview> {
  const { data } = await http.post<ApiResult<OrderReview>>(`/api/orders/${orderId}/reviews`, {
    rating: payload.rating,
    comment: payload.comment?.trim() || null
  })
  return data.data
}

export async function listOrderReviewsApi(orderId: number): Promise<OrderReview[]> {
  const { data } = await http.get<ApiResult<OrderReview[]>>(`/api/orders/${orderId}/reviews`)
  return data.data
}

export async function fetchUserReputationApi(
  userId: number,
  page = 1,
  size = 10
): Promise<UserReputation> {
  const { data } = await http.get<ApiResult<UserReputation>>(`/api/users/${userId}/reviews`, {
    params: { page, size }
  })
  return data.data
}
