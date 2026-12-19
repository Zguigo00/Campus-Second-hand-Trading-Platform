import type { OrderStatus } from '@/api/orders'
import type { OrderReview } from '@/api/reviews'

export function creditDeltaLabel(rating: number): string {
  if (rating === 5) return '+2 信用分（好评）'
  if (rating === 4) return '+1 信用分（好评）'
  if (rating === 3) return '0 信用分（中评）'
  return '-3 信用分（差评）'
}

export function canSubmitOrderReview(
  orderStatus: OrderStatus,
  existingReviews: OrderReview[],
  currentUserId: number | undefined,
  buyerId: number,
  sellerId: number
): boolean {
  if (orderStatus !== 'COMPLETED' || !currentUserId) {
    return false
  }
  const isParticipant = currentUserId === buyerId || currentUserId === sellerId
  if (!isParticipant) {
    return false
  }
  return !existingReviews.some((r) => r.reviewerId === currentUserId)
}
