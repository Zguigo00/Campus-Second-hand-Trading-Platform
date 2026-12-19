import { http, type ApiResult } from './http'

export interface UserProfile {
  id: number
  studentNo: string
  email: string
  nickname: string
  avatarKey: string | null
  collegeId: number | null
  major: string | null
  grade: string | null
  defaultPickupPointId: number | null
  role: 'STUDENT' | 'ADMIN'
  creditScore: number
  positiveReviews: number
  totalReviews: number
}

export interface AuthTokenPayload {
  accessToken: string
  refreshToken: string
  expiresInSeconds: number
  user: UserProfile
}

export interface RegisterPayload {
  studentNo: string
  email: string
  password: string
  nickname: string
  collegeId?: number | null
  major?: string
  grade?: string
  defaultPickupPointId?: number | null
  turnstileToken?: string
}

export interface LoginPayload {
  account: string
  password: string
  turnstileToken?: string
}

export async function registerApi(payload: RegisterPayload): Promise<AuthTokenPayload> {
  const { data } = await http.post<ApiResult<AuthTokenPayload>>('/api/auth/register', payload)
  return data.data
}

export async function loginApi(payload: LoginPayload): Promise<AuthTokenPayload> {
  const { data } = await http.post<ApiResult<AuthTokenPayload>>('/api/auth/login', payload)
  return data.data
}

export async function logoutApi(refreshToken: string | null): Promise<void> {
  await http.post('/api/auth/logout', { refreshToken })
}

export async function fetchMeApi(): Promise<UserProfile> {
  const { data } = await http.get<ApiResult<UserProfile>>('/api/users/me')
  return data.data
}
