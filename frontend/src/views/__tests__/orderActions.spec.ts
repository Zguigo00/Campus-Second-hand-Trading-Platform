import { describe, expect, it } from 'vitest'
import {
  formatDateTime,
  getAvailableOrderActions,
  shouldRefreshIdempotencyTokenAfterOrderError,
  shouldShowQuantityStepper
} from '../orderActions'

describe('orderActions view helpers', () => {
  it('hides quantity stepper for scarce single-stock items and shows it for multi-stock items', () => {
    expect(shouldShowQuantityStepper(1)).toBe(false)
    expect(shouldShowQuantityStepper(0)).toBe(false)
    expect(shouldShowQuantityStepper(2)).toBe(true)
    expect(shouldShowQuantityStepper(5)).toBe(true)
  })

  it('computes role-aware actions across order lifecycle and mutual cancellation', () => {
    const pendingBuyer = getAvailableOrderActions(
      { status: 'PENDING_CONFIRM', buyerId: 20, sellerId: 10, cancelRequestedBy: null },
      20
    )
    expect(pendingBuyer.canBuyerCancelPending).toBe(true)
    expect(pendingBuyer.canSellerConfirm).toBe(false)

    const pendingSeller = getAvailableOrderActions(
      { status: 'PENDING_CONFIRM', buyerId: 20, sellerId: 10, cancelRequestedBy: null },
      10
    )
    expect(pendingSeller.canSellerConfirm).toBe(true)
    expect(pendingSeller.canSellerReject).toBe(true)
    expect(pendingSeller.canBuyerCancelPending).toBe(false)

    const meetupBuyer = getAvailableOrderActions(
      { status: 'MEETUP_PENDING', buyerId: 20, sellerId: 10, cancelRequestedBy: null },
      20
    )
    expect(meetupBuyer.canBuyerComplete).toBe(true)
    expect(meetupBuyer.canSellerComplete).toBe(false)
    expect(meetupBuyer.canRequestMutualCancel).toBe(true)

    const meetupSeller = getAvailableOrderActions(
      { status: 'MEETUP_PENDING', buyerId: 20, sellerId: 10, cancelRequestedBy: null },
      10
    )
    expect(meetupSeller.canSellerComplete).toBe(true)
    expect(meetupSeller.canBuyerComplete).toBe(false)
    expect(meetupSeller.canRequestMutualCancel).toBe(true)

    const meetupCancelRequestedByBuyer = getAvailableOrderActions(
      { status: 'MEETUP_PENDING', buyerId: 20, sellerId: 10, cancelRequestedBy: 20 },
      10
    )
    expect(meetupCancelRequestedByBuyer.canRespondToCancelRequest).toBe(true)
    expect(meetupCancelRequestedByBuyer.canRequestMutualCancel).toBe(false)

    const requesterView = getAvailableOrderActions(
      { status: 'MEETUP_PENDING', buyerId: 20, sellerId: 10, cancelRequestedBy: 20 },
      20
    )
    expect(requesterView.canRespondToCancelRequest).toBe(false)
    expect(requesterView.waitingForCounterpartyCancelApproval).toBe(true)
  })

  it('parses offset-less backend LocalDateTime strictly as Asia/Shanghai and chooses safe idempotency retry strategy', () => {
    const formatted = formatDateTime('2026-12-19T16:30:05')
    expect(formatted).toContain('2026')
    expect(formatted).toContain('16:30:05')

    expect(shouldRefreshIdempotencyTokenAfterOrderError(undefined, undefined)).toBe('UNKNOWN_OUTCOME')
    expect(shouldRefreshIdempotencyTokenAfterOrderError(502, undefined)).toBe('UNKNOWN_OUTCOME')
    expect(shouldRefreshIdempotencyTokenAfterOrderError(429, 42900)).toBe('KEEP')
    expect(shouldRefreshIdempotencyTokenAfterOrderError(400, 40001)).toBe('KEEP')
    expect(shouldRefreshIdempotencyTokenAfterOrderError(409, 40902)).toBe('REFRESH')
    expect(shouldRefreshIdempotencyTokenAfterOrderError(400, 40000)).toBe('REFRESH')
  })
})
