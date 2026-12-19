import type { OrderStatus } from '@/api/orders'

export interface OrderActionSubject {
  status: OrderStatus
  buyerId: number
  sellerId: number
  cancelRequestedBy: number | null
}

export interface AvailableOrderActions {
  isBuyer: boolean
  isSeller: boolean
  canSellerConfirm: boolean
  canSellerReject: boolean
  canBuyerCancelPending: boolean
  canBuyerComplete: boolean
  canSellerCompleteWithCode: boolean
  canRequestMutualCancel: boolean
  canRespondToCancelRequest: boolean
  waitingForCounterpartyCancelApproval: boolean
}

export function shouldShowQuantityStepper(stock: number): boolean {
  return Number.isFinite(stock) && stock > 1
}

export function getAvailableOrderActions(
  order: OrderActionSubject,
  currentUserId: number | null | undefined
): AvailableOrderActions {
  const isBuyer = Boolean(currentUserId && currentUserId === order.buyerId)
  const isSeller = Boolean(currentUserId && currentUserId === order.sellerId)
  const isParticipant = isBuyer || isSeller
  const isPending = order.status === 'PENDING_CONFIRM'
  const isMeetup = order.status === 'MEETUP_PENDING'
  const hasCancelRequest = order.cancelRequestedBy != null

  return {
    isBuyer,
    isSeller,
    canSellerConfirm: isSeller && isPending,
    canSellerReject: isSeller && isPending,
    canBuyerCancelPending: isBuyer && isPending,
    canBuyerComplete: isBuyer && isMeetup,
    canSellerCompleteWithCode: isSeller && isMeetup,
    canRequestMutualCancel: isParticipant && isMeetup && !hasCancelRequest,
    canRespondToCancelRequest: isParticipant && isMeetup && hasCancelRequest && order.cancelRequestedBy !== currentUserId,
    waitingForCounterpartyCancelApproval: isParticipant && isMeetup && hasCancelRequest && order.cancelRequestedBy === currentUserId
  }
}

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return '—'
  const hasExplicitZone = /(?:Z|[+-]\d{2}:?\d{2})$/i.test(iso)
  const normalized = hasExplicitZone ? iso : `${iso}+08:00`
  const d = new Date(normalized)
  if (Number.isNaN(d.getTime())) return iso
  return d.toLocaleString('zh-CN', { hour12: false, timeZone: 'Asia/Shanghai' })
}

export type TokenRetryStrategy = 'REFRESH' | 'KEEP' | 'UNKNOWN_OUTCOME'

export function shouldRefreshIdempotencyTokenAfterOrderError(
  httpStatus?: number,
  apiCode?: number
): TokenRetryStrategy {
  if (!httpStatus) {
    return 'UNKNOWN_OUTCOME'
  }
  if (httpStatus === 429 || (httpStatus === 400 && apiCode === 40001)) {
    return 'KEEP'
  }
  if (httpStatus >= 500) {
    return 'UNKNOWN_OUTCOME'
  }
  return 'REFRESH'
}
