import axios, {
  type AxiosAdapter,
  type AxiosError,
  type AxiosInstance,
  type InternalAxiosRequestConfig
} from 'axios'

export interface ApiResult<T> {
  code: number
  message: string
  data: T
  traceId: string | null
  timestamp: number
}

export interface TokenStorage {
  getAccessToken(): string | null
  getRefreshToken(): string | null
  setTokens(accessToken: string, refreshToken: string): void
  clear(): void
}

const ACCESS_KEY = 'campus_access_token'
const REFRESH_KEY = 'campus_refresh_token'

export const browserTokenStorage: TokenStorage = {
  getAccessToken: () => (typeof localStorage !== 'undefined' ? localStorage.getItem(ACCESS_KEY) : null),
  getRefreshToken: () => (typeof localStorage !== 'undefined' ? localStorage.getItem(REFRESH_KEY) : null),
  setTokens: (accessToken: string, refreshToken: string) => {
    if (typeof localStorage !== 'undefined') {
      localStorage.setItem(ACCESS_KEY, accessToken)
      localStorage.setItem(REFRESH_KEY, refreshToken)
    }
  },
  clear: () => {
    if (typeof localStorage !== 'undefined') {
      localStorage.removeItem(ACCESS_KEY)
      localStorage.removeItem(REFRESH_KEY)
    }
  }
}

const globalAuthClearedHandlers = new Set<() => void>()

export function registerAuthClearedHandler(handler: () => void): () => void {
  globalAuthClearedHandlers.add(handler)
  return () => {
    globalAuthClearedHandlers.delete(handler)
  }
}

function notifyAuthCleared(localHandler?: () => void) {
  localHandler?.()
  globalAuthClearedHandlers.forEach((fn) => fn())
}

interface RetryableConfig extends InternalAxiosRequestConfig {
  _retried?: boolean
}

export interface HttpClientOptions {
  baseURL: string
  storage: TokenStorage
  adapter?: AxiosAdapter
  onAuthCleared?: () => void
}

export function createHttpClient(options: HttpClientOptions): AxiosInstance {
  const { baseURL, storage, adapter, onAuthCleared } = options

  const client = axios.create({
    baseURL,
    timeout: 15000,
    adapter
  })

  const refreshClient = axios.create({
    baseURL,
    timeout: 15000,
    adapter
  })

  let inflightRefresh: Promise<string> | null = null

  client.interceptors.request.use((config) => {
    const token = storage.getAccessToken()
    if (token && !config.headers?.Authorization) {
      config.headers.Authorization = `Bearer ${token}`
    }
    return config
  })

  client.interceptors.response.use(
    (response) => response,
    async (error: AxiosError) => {
      const original = error.config as RetryableConfig | undefined
      const status = error.response?.status
      const url = original?.url ?? ''

      const isAuthEndpoint =
        url.includes('/api/auth/login') ||
        url.includes('/api/auth/register') ||
        url.includes('/api/auth/refresh') ||
        url.includes('/api/auth/logout')

      if (status !== 401 || !original || original._retried || isAuthEndpoint) {
        return Promise.reject(error)
      }

      const currentRefreshToken = storage.getRefreshToken()
      if (!currentRefreshToken) {
        storage.clear()
        notifyAuthCleared(onAuthCleared)
        return Promise.reject(error)
      }

      original._retried = true

      try {
        if (!inflightRefresh) {
          inflightRefresh = refreshClient
            .post<ApiResult<{ accessToken: string; refreshToken: string }>>('/api/auth/refresh', {
              refreshToken: currentRefreshToken
            })
            .then((res) => {
              const payload = res.data?.data
              if (!payload?.accessToken || !payload?.refreshToken) {
                throw new Error('Malformed refresh response')
              }
              storage.setTokens(payload.accessToken, payload.refreshToken)
              return payload.accessToken
            })
            .catch((refreshErr) => {
              storage.clear()
              notifyAuthCleared(onAuthCleared)
              throw refreshErr
            })
            .finally(() => {
              inflightRefresh = null
            })
        }

        const newAccessToken = await inflightRefresh
        original.headers.Authorization = `Bearer ${newAccessToken}`
        return client(original)
      } catch (refreshError) {
        return Promise.reject(refreshError)
      }
    }
  )

  return client
}

export const http = createHttpClient({
  baseURL: import.meta.env.VITE_API_BASE_URL || '',
  storage: browserTokenStorage
})
