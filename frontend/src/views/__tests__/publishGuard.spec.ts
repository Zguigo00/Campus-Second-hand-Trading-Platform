import { describe, expect, it } from 'vitest'
import { evaluateEditAccess, minEditableStock } from '../publishGuard'

describe('publishGuard helpers', () => {
  it('blocks non-owners and terminal-state items from entering edit mode', () => {
    expect(evaluateEditAccess({ sellerId: 10, status: 'ON_SALE' }, 99)).toEqual({
      allowed: false,
      reason: '无权编辑他人发布的商品'
    })
    expect(evaluateEditAccess({ sellerId: 10, status: 'SOLD' }, 10)).toEqual({
      allowed: false,
      reason: '已售出或已违规下架的商品不可编辑'
    })
    expect(evaluateEditAccess({ sellerId: 10, status: 'REMOVED' }, 10)).toEqual({
      allowed: false,
      reason: '已售出或已违规下架的商品不可编辑'
    })
    expect(evaluateEditAccess({ sellerId: 10, status: 'LOCKED' }, 10)).toEqual({
      allowed: true
    })
  })

  it('preserves zero stock floor on LOCKED items instead of coercing 0 to 1', () => {
    expect(minEditableStock(0, 1)).toBe(0)
    expect(minEditableStock(3, 2)).toBe(3)
    expect(minEditableStock(1, 0)).toBe(1)
  })
})
