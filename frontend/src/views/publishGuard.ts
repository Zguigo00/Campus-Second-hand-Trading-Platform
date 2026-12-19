import type { ItemStatus } from '@/api/items'

export interface EditAccessResult {
  allowed: boolean
  reason?: string
}

export function evaluateEditAccess(
  item: { sellerId: number; status: ItemStatus },
  currentUserId: number | null | undefined
): EditAccessResult {
  if (!currentUserId || item.sellerId !== currentUserId) {
    return { allowed: false, reason: '无权编辑他人发布的商品' }
  }
  if (item.status === 'SOLD' || item.status === 'REMOVED') {
    return { allowed: false, reason: '已售出或已违规下架的商品不可编辑' }
  }
  return { allowed: true }
}

export function minEditableStock(initialStock: number, lockedStock: number): number {
  if (lockedStock > 0) {
    return Math.max(0, initialStock)
  }
  return 1
}
