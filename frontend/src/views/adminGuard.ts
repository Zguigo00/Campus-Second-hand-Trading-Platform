import type { ReportResolutionAction, ReportTargetType } from '@/api/reports'

export type AdminAccessDecision = 'LOGIN' | 'FORBIDDEN' | 'ALLOW'

export function evaluateAdminAccess(
  isAuthenticated: boolean,
  role: string | undefined
): AdminAccessDecision {
  if (!isAuthenticated) {
    return 'LOGIN'
  }
  if (role !== 'ADMIN') {
    return 'FORBIDDEN'
  }
  return 'ALLOW'
}

export function availableResolutionActions(targetType: ReportTargetType): ReportResolutionAction[] {
  if (targetType === 'ORDER') {
    return ['DISMISS', 'FORCE_CANCEL_ORDER', 'REMOVE_ITEM', 'BAN_TARGET_USER']
  }
  return ['DISMISS', 'REMOVE_ITEM', 'BAN_TARGET_USER']
}
