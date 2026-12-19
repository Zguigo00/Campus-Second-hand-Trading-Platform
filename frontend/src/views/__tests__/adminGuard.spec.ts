import { describe, expect, it } from 'vitest'
import { availableResolutionActions, evaluateAdminAccess } from '../adminGuard'

describe('adminGuard', () => {
  it('enforces authentication and ADMIN role for governance routes', () => {
    expect(evaluateAdminAccess(false, undefined)).toBe('LOGIN')
    expect(evaluateAdminAccess(true, 'STUDENT')).toBe('FORBIDDEN')
    expect(evaluateAdminAccess(true, 'ADMIN')).toBe('ALLOW')
  })

  it('scopes FORCE_CANCEL_ORDER resolution action strictly to ORDER reports', () => {
    const itemActions = availableResolutionActions('ITEM')
    expect(itemActions).toContain('DISMISS')
    expect(itemActions).toContain('REMOVE_ITEM')
    expect(itemActions).toContain('BAN_TARGET_USER')
    expect(itemActions).not.toContain('FORCE_CANCEL_ORDER')

    const orderActions = availableResolutionActions('ORDER')
    expect(orderActions).toContain('FORCE_CANCEL_ORDER')
    expect(orderActions).toContain('BAN_TARGET_USER')
  })
})
