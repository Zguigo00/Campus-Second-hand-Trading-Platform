import { http, type ApiResult } from './http'

export type ItemCondition = 'BRAND_NEW' | 'LIKE_NEW' | 'GOOD' | 'FAIR'
export type ItemStatus = 'ON_SALE' | 'OFF_SHELF' | 'LOCKED' | 'SOLD' | 'REMOVED'
export type ItemSortBy = 'LATEST' | 'PRICE_ASC' | 'PRICE_DESC' | 'HOT'

export const CONDITION_LABELS: Record<ItemCondition, string> = {
  BRAND_NEW: '全新未拆',
  LIKE_NEW: '几乎全新',
  GOOD: '成色良好',
  FAIR: '明显使用痕迹'
}

export const STATUS_LABELS: Record<ItemStatus, string> = {
  ON_SALE: '在售中',
  OFF_SHELF: '已下架',
  LOCKED: '已锁单',
  SOLD: '已售出',
  REMOVED: '违规下架'
}

export interface PageResult<T> {
  records: T[]
  total: number
  page: number
  size: number
}

export interface ItemSummary {
  id: number
  sellerId: number
  categoryId: number
  collegeId: number | null
  pickupPointId: number | null
  pickupLocation: string | null
  title: string
  price: number
  originalPrice: number | null
  itemCondition: ItemCondition
  status: ItemStatus
  stock: number
  lockedStock: number
  viewCount: number
  coverImageUrl: string | null
  createdAt: string
}

export interface ItemDetail {
  id: number
  sellerId: number
  sellerNickname: string | null
  sellerCreditScore: number | null
  categoryId: number
  collegeId: number | null
  pickupPointId: number | null
  pickupLocation: string | null
  title: string
  description: string
  price: number
  originalPrice: number | null
  itemCondition: ItemCondition
  status: ItemStatus
  stock: number
  lockedStock: number
  viewCount: number
  imageKeys: string[]
  imageUrls: string[]
  createdAt: string
  updatedAt: string
}

export interface ItemSearchParams {
  categoryId?: number
  collegeId?: number
  pickupPointId?: number
  condition?: ItemCondition
  minPrice?: number
  maxPrice?: number
  keyword?: string
  sort?: ItemSortBy
  page?: number
  size?: number
}

export interface CreateItemPayload {
  title: string
  description?: string
  price: number
  originalPrice?: number | null
  itemCondition?: ItemCondition
  categoryId: number
  collegeId?: number | null
  pickupPointId?: number | null
  pickupLocation?: string | null
  stock?: number
  imageKeys?: string[]
  turnstileToken?: string
}

export interface UpdateItemPayload {
  title: string
  description?: string
  price: number
  originalPrice?: number | null
  itemCondition?: ItemCondition
  categoryId: number
  collegeId?: number | null
  pickupPointId?: number | null
  pickupLocation?: string | null
  stock?: number
  imageKeys?: string[]
}

export async function searchItemsApi(params: ItemSearchParams): Promise<PageResult<ItemSummary>> {
  const { data } = await http.get<ApiResult<PageResult<ItemSummary>>>('/api/items', { params })
  return data.data
}

export async function fetchHotItemsApi(limit = 6): Promise<ItemSummary[]> {
  const { data } = await http.get<ApiResult<ItemSummary[]>>('/api/items/hot', { params: { limit } })
  return data.data
}

export async function fetchItemDetailApi(id: number): Promise<ItemDetail> {
  const { data } = await http.get<ApiResult<ItemDetail>>(`/api/items/${id}`)
  return data.data
}

export async function fetchMyItemsApi(params: { status?: ItemStatus; page?: number; size?: number }): Promise<PageResult<ItemSummary>> {
  const { data } = await http.get<ApiResult<PageResult<ItemSummary>>>('/api/items/mine', { params })
  return data.data
}

export async function createItemApi(payload: CreateItemPayload): Promise<ItemDetail> {
  const { data } = await http.post<ApiResult<ItemDetail>>('/api/items', payload)
  return data.data
}

export async function updateItemApi(id: number, payload: UpdateItemPayload): Promise<ItemDetail> {
  const { data } = await http.put<ApiResult<ItemDetail>>(`/api/items/${id}`, payload)
  return data.data
}

export async function offShelfItemApi(id: number): Promise<void> {
  await http.post(`/api/items/${id}/off-shelf`)
}

export async function onShelfItemApi(id: number): Promise<void> {
  await http.post(`/api/items/${id}/on-shelf`)
}
