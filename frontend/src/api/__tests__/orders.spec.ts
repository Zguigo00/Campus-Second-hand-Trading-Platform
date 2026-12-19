import { describe, expect, it, vi } from 'vitest'
import { createOrderApi, issueIdempotencyTokenApi } from '../orders'

describe('orders api client', () => {
  it('attaches Idempotency-Key header when creating an order', async () => {
    const postSpy = vi.fn().mockResolvedValue({
      data: {
        code: 0,
        data: { id: 501, status: 'PENDING_CONFIRM' }
      }
    })
    const result = await createOrderApi(
      { itemId: 10, quantity: 1, pickupLocation: '图书馆南门', meetupTimeNote: '下课后' },
      'idem-key-abc',
      { post: postSpy } as never
    )

    expect(result.id).toBe(501)
    expect(postSpy).toHaveBeenCalledWith(
      '/api/orders',
      { itemId: 10, quantity: 1, pickupLocation: '图书馆南门', meetupTimeNote: '下课后' },
      { headers: { 'Idempotency-Key': 'idem-key-abc' } }
    )
  })

  it('fetches one-time idempotency token from backend', async () => {
    const postSpy = vi.fn().mockResolvedValue({
      data: {
        code: 0,
        data: { token: 'tok-999', expiresInSeconds: 600 }
      }
    })
    const res = await issueIdempotencyTokenApi({ post: postSpy } as never)
    expect(res.token).toBe('tok-999')
    expect(res.expiresInSeconds).toBe(600)
  })
})
