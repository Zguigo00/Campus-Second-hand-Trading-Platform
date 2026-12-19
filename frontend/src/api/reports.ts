import { http, type ApiResult } from './http'
import type { PageResult } from './items'

export type ReportTargetType = 'ITEM' | 'ORDER'
export type ReportStatus = 'PENDING' | 'RESOLVED' | 'DISMISSED'
export type ReportResolutionAction =
  | 'DISMISS'
  | 'REMOVE_ITEM'
  | 'BAN_TARGET_USER'
  | 'FORCE_CANCEL_ORDER'

export const REPORT_STATUS_LABELS: Record<ReportStatus, string> = {
  PENDING: '待审核',
  RESOLVED: '已处理',
  DISMISSED: '已忽略'
}

export const REPORT_ACTION_LABELS: Record<ReportResolutionAction, string> = {
  DISMISS: '忽略该举报',
  REMOVE_ITEM: '强制下架商品',
  BAN_TARGET_USER: '封禁被举报人（级联处理）',
  FORCE_CANCEL_ORDER: '强制关闭订单（可判责扣3分）'
}

export interface ReportItem {
  id: number
  reporterId: number
  reporterNickname: string
  targetType: ReportTargetType
  targetId: number
  targetSummary: string
  targetOwnerId: number | null
  reason: string
  detail: string | null
  evidenceUrls: string[]
  status: ReportStatus
  handledBy: number | null
  resolutionNote: string | null
  handledAt: string | null
  createdAt: string
}

export interface SubmitReportPayload {
  targetType: ReportTargetType
  targetId: number
  reason: string
  detail?: string | null
  evidenceKeys?: string[]
  turnstileToken?: string
}

export async function submitReportApi(payload: SubmitReportPayload): Promise<ReportItem> {
  const { data } = await http.post<ApiResult<ReportItem>>('/api/reports', {
    targetType: payload.targetType,
    targetId: payload.targetId,
    reason: payload.reason,
    detail: payload.detail?.trim() || null,
    evidenceKeys: payload.evidenceKeys ?? [],
    turnstileToken: payload.turnstileToken || null
  })
  return data.data
}

export async function listMyReportsApi(page = 1, size = 10): Promise<PageResult<ReportItem>> {
  const { data } = await http.get<ApiResult<PageResult<ReportItem>>>('/api/reports/mine', {
    params: { page, size }
  })
  return data.data
}
