import { describe, expect, it } from 'vitest'
import { canSubmitOrderReview, creditDeltaLabel } from '../reviewHelper'
import type { OrderReview } from '@/api/reviews'

function makeReview(reviewerId: number): OrderReview {
  return {
    id: 1,
    orderId: 100,
    reviewerId,
    reviewerNickname: '同学',
    revieweeId: reviewerId === 20 ? 10 : 20,
    revieweeNickname: '对方',
    rating: 5,
    comment: '好评',
    createdAt: '2026-12-19T17:00:00'
  }
}

describe('reviewHelper', () => {
  it('formats credit delta preview per specification', () => {
    expect(creditDeltaLabel(5)).toBe('+2 信用分（好评）')
    expect(creditDeltaLabel(4)).toBe('+1 信用分（好评）')
    expect(creditDeltaLabel(3)).toBe('0 信用分（中评）')
    expect(creditDeltaLabel(2)).toBe('-3 信用分（差评）')
    expect(creditDeltaLabel(1)).toBe('-3 信用分（差评）')
  })

  it('allows review only for completed orders when current participant has not reviewed yet', () => {
    expect(canSubmitOrderReview('MEETUP_PENDING', [], 20, 20, 10)).toBe(false)
    expect(canSubmitOrderReview('COMPLETED', [], 999, 20, 10)).toBe(false)
    expect(canSubmitOrderReview('COMPLETED', [], 20, 20, 10)).toBe(true)
    expect(canSubmitOrderReview('COMPLETED', [makeReview(10)], 20, 20, 10)).toBe(true)
    expect(canSubmitOrderReview('COMPLETED', [makeReview(20)], 20, 20, 10)).toBe(false)
    expect(canSubmitOrderReview('COMPLETED', [makeReview(20)], 10, 20, 10)).toBe(true)
  })
})
