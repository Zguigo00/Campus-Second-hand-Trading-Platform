import { http, type ApiResult } from './http'
import type { PageResult } from './items'
import type { AnnouncementItem } from './reference'
import type { ReportItem, ReportResolutionAction, ReportStatus } from './reports'

export interface AdminUserSummary {
  id: number
  studentNo: string
  email: string
  nickname: string
  role: 'STUDENT' | 'ADMIN'
  status: 'ACTIVE' | 'BANNED'
  creditScore: number
  positiveReviews: number
  totalReviews: number
  createdAt: string
}

export interface BanCascadeResult {
  userId: number
  offShelvedItems: number
  cancelledOrders: number
}

export interface AdminCollege {
  id: number
  code: string
  name: string
  enabled: boolean
  sortOrder: number
}

export interface AdminCategory {
  id: number
  code: string
  name: string
  enabled: boolean
  sortOrder: number
}

export interface AdminPickupPoint {
  id: number
  collegeId: number | null
  name: string
  locationDesc: string | null
  enabled: boolean
  sortOrder: number
}

export interface AuditLogItem {
  id: number
  operatorId: number
  operatorNickname: string
  action: string
  targetType: string
  targetId: string
  summary: string | null
  clientIp: string | null
  createdAt: string
}

export async function listAdminReportsApi(params: {
  status?: ReportStatus | ''
  page?: number
  size?: number
}): Promise<PageResult<ReportItem>> {
  const query: Record<string, string | number> = {
    page: params.page ?? 1,
    size: params.size ?? 20
  }
  if (params.status) query.status = params.status
  const { data } = await http.get<ApiResult<PageResult<ReportItem>>>('/api/admin/reports', {
    params: query
  })
  return data.data
}

export async function handleAdminReportApi(
  reportId: number,
  payload: {
    action: ReportResolutionAction
    faultUserId?: number | null
    resolutionNote?: string | null
  }
): Promise<ReportItem> {
  const { data } = await http.post<ApiResult<ReportItem>>(`/api/admin/reports/${reportId}/handle`, {
    action: payload.action,
    faultUserId: payload.faultUserId ?? null,
    resolutionNote: payload.resolutionNote?.trim() || null
  })
  return data.data
}

export async function listAdminUsersApi(params: {
  keyword?: string
  status?: 'ACTIVE' | 'BANNED' | ''
  page?: number
  size?: number
}): Promise<PageResult<AdminUserSummary>> {
  const query: Record<string, string | number> = {
    page: params.page ?? 1,
    size: params.size ?? 20
  }
  if (params.keyword?.trim()) query.keyword = params.keyword.trim()
  if (params.status) query.status = params.status
  const { data } = await http.get<ApiResult<PageResult<AdminUserSummary>>>('/api/admin/users', {
    params: query
  })
  return data.data
}

export async function banUserApi(userId: number, reason?: string): Promise<BanCascadeResult> {
  const { data } = await http.post<ApiResult<BanCascadeResult>>(`/api/admin/users/${userId}/ban`, {
    reason: reason?.trim() || null
  })
  return data.data
}

export async function unbanUserApi(userId: number): Promise<void> {
  await http.post(`/api/admin/users/${userId}/unban`)
}

export async function listAdminCollegesApi(): Promise<AdminCollege[]> {
  const { data } = await http.get<ApiResult<AdminCollege[]>>('/api/admin/colleges')
  return data.data
}

export async function createCollegeApi(payload: { code: string; name: string; sortOrder?: number }): Promise<AdminCollege> {
  const { data } = await http.post<ApiResult<AdminCollege>>('/api/admin/colleges', payload)
  return data.data
}

export async function toggleCollegeApi(id: number, enabled: boolean): Promise<AdminCollege> {
  const { data } = await http.patch<ApiResult<AdminCollege>>(`/api/admin/colleges/${id}`, { enabled })
  return data.data
}

export async function listAdminCategoriesApi(): Promise<AdminCategory[]> {
  const { data } = await http.get<ApiResult<AdminCategory[]>>('/api/admin/categories')
  return data.data
}

export async function createCategoryApi(payload: { code: string; name: string; sortOrder?: number }): Promise<AdminCategory> {
  const { data } = await http.post<ApiResult<AdminCategory>>('/api/admin/categories', payload)
  return data.data
}

export async function toggleCategoryApi(id: number, enabled: boolean): Promise<AdminCategory> {
  const { data } = await http.patch<ApiResult<AdminCategory>>(`/api/admin/categories/${id}`, { enabled })
  return data.data
}

export async function listAdminPickupPointsApi(): Promise<AdminPickupPoint[]> {
  const { data } = await http.get<ApiResult<AdminPickupPoint[]>>('/api/admin/pickup-points')
  return data.data
}

export async function createPickupPointApi(payload: {
  collegeId?: number | null
  name: string
  locationDesc?: string | null
  sortOrder?: number
}): Promise<AdminPickupPoint> {
  const { data } = await http.post<ApiResult<AdminPickupPoint>>('/api/admin/pickup-points', payload)
  return data.data
}

export async function togglePickupPointApi(id: number, enabled: boolean): Promise<AdminPickupPoint> {
  const { data } = await http.patch<ApiResult<AdminPickupPoint>>(`/api/admin/pickup-points/${id}`, { enabled })
  return data.data
}

export async function listAdminAnnouncementsApi(): Promise<AnnouncementItem[]> {
  const { data } = await http.get<ApiResult<AnnouncementItem[]>>('/api/admin/announcements')
  return data.data
}

export async function createAnnouncementApi(payload: {
  title: string
  content: string
  pinned: boolean
  published: boolean
}): Promise<AnnouncementItem> {
  const { data } = await http.post<ApiResult<AnnouncementItem>>('/api/admin/announcements', payload)
  return data.data
}

export async function deleteAnnouncementApi(id: number): Promise<void> {
  await http.delete(`/api/admin/announcements/${id}`)
}

export async function listAuditLogsApi(page = 1, size = 20): Promise<PageResult<AuditLogItem>> {
  const { data } = await http.get<ApiResult<PageResult<AuditLogItem>>>('/api/admin/audit-logs', {
    params: { page, size }
  })
  return data.data
}
