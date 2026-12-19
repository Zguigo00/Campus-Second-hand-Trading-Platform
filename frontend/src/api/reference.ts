import { http, type ApiResult } from './http'

export interface CollegeItem {
  id: number
  code: string
  name: string
}

export interface CategoryItem {
  id: number
  code: string
  name: string
}

export interface PickupPointItem {
  id: number
  collegeId: number | null
  name: string
  locationDesc: string | null
}

export interface BootstrapReference {
  colleges: CollegeItem[]
  categories: CategoryItem[]
  pickupPoints: PickupPointItem[]
}

export async function fetchBootstrapReference(): Promise<BootstrapReference> {
  const { data } = await http.get<ApiResult<BootstrapReference>>('/api/reference/bootstrap')
  return data.data
}
