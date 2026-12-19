import { describe, expect, it, vi } from 'vitest'
import type { AxiosAdapter, InternalAxiosRequestConfig } from 'axios'
import { createHttpClient, registerAuthClearedHandler, type TokenStorage } from '../http'

describe('createHttpClient single-flight 401 refresh queue', () => {
  it('triggers only one refresh call for concurrent 401 responses and replays all queued requests', async () => {
    let accessToken: string | null = 'expired-access-token'
    let refreshToken: string | null = 'refresh-token-1'
    const cleared = vi.fn(() => {
      accessToken = null
      refreshToken = null
    })

    const storage: TokenStorage = {
      getAccessToken: () => accessToken,
      getRefreshToken: () => refreshToken,
      setTokens: (a, r) => {
        accessToken = a
        refreshToken = r
      },
      clear: cleared
    }

    let refreshCount = 0
    const adapter: AxiosAdapter = async (config: InternalAxiosRequestConfig) => {
      const authHeader = String(config.headers?.Authorization ?? '')

      if (config.url === '/api/auth/refresh') {
        refreshCount++
        await new Promise((resolve) => setTimeout(resolve, 25))
        return {
          status: 200,
          statusText: 'OK',
          headers: {},
          config,
          data: {
            code: 0,
            message: 'ok',
            data: {
              accessToken: 'fresh-access-token',
              refreshToken: 'refresh-token-2',
              expiresInSeconds: 1800
            }
          }
        }
      }

      if (authHeader !== 'Bearer fresh-access-token') {
        const err = Object.assign(new Error('Unauthorized'), {
          isAxiosError: true,
          config,
          response: {
            status: 401,
            statusText: 'Unauthorized',
            headers: {},
            config,
            data: { code: 40101, message: 'Access token expired', data: null }
          }
        })
        throw err
      }

      return {
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
        data: { code: 0, message: 'ok', data: { path: config.url } }
      }
    }

    const client = createHttpClient({ baseURL: 'http://localhost:8080', storage, adapter })

    const results = await Promise.all([
      client.get('/api/users/me'),
      client.get('/api/items/mine'),
      client.get('/api/notifications/unread')
    ])

    expect(refreshCount).toBe(1)
    expect(accessToken).toBe('fresh-access-token')
    expect(refreshToken).toBe('refresh-token-2')
    expect(cleared).not.toHaveBeenCalled()
    expect(results.map((r) => r.data.data.path)).toEqual([
      '/api/users/me',
      '/api/items/mine',
      '/api/notifications/unread'
    ])
  })

  it('clears tokens when refresh fails', async () => {
    let accessToken: string | null = 'expired-access-token'
    let refreshToken: string | null = 'bad-refresh-token'
    const cleared = vi.fn(() => {
      accessToken = null
      refreshToken = null
    })

    const storage: TokenStorage = {
      getAccessToken: () => accessToken,
      getRefreshToken: () => refreshToken,
      setTokens: (a, r) => {
        accessToken = a
        refreshToken = r
      },
      clear: cleared
    }

    const adapter: AxiosAdapter = async (config: InternalAxiosRequestConfig) => {
      throw Object.assign(new Error('Unauthorized'), {
        isAxiosError: true,
        config,
        response: {
          status: 401,
          statusText: 'Unauthorized',
          headers: {},
          config,
          data: { code: 40100, message: 'Unauthorized', data: null }
        }
      })
    }

    const client = createHttpClient({ baseURL: 'http://localhost:8080', storage, adapter })

    await expect(client.get('/api/users/me')).rejects.toThrow()
    expect(cleared).toHaveBeenCalledTimes(1)
  })

  it('does not trigger silent refresh when /api/auth/logout returns 401', async () => {
    let refreshCalls = 0
    const storage: TokenStorage = {
      getAccessToken: () => 'expired-access-token',
      getRefreshToken: () => 'live-refresh-token',
      setTokens: vi.fn(),
      clear: vi.fn()
    }

    const adapter: AxiosAdapter = async (config: InternalAxiosRequestConfig) => {
      if (config.url === '/api/auth/refresh') {
        refreshCalls++
      }
      throw Object.assign(new Error('Unauthorized'), {
        isAxiosError: true,
        config,
        response: {
          status: 401,
          statusText: 'Unauthorized',
          headers: {},
          config,
          data: { code: 40101, message: 'Access token expired', data: null }
        }
      })
    }

    const client = createHttpClient({ baseURL: 'http://localhost:8080', storage, adapter })

    await expect(client.post('/api/auth/logout', { refreshToken: 'live-refresh-token' })).rejects.toThrow()
    expect(refreshCalls).toBe(0)
  })

  it('invokes global registered auth-cleared handler when refresh fails', async () => {
    const handler = vi.fn()
    const unregister = registerAuthClearedHandler(handler)
    const storage: TokenStorage = {
      getAccessToken: () => 'expired-access',
      getRefreshToken: () => 'revoked-refresh',
      setTokens: vi.fn(),
      clear: vi.fn()
    }
    const adapter: AxiosAdapter = async (config: InternalAxiosRequestConfig) => {
      throw Object.assign(new Error('Unauthorized'), {
        isAxiosError: true,
        config,
        response: {
          status: 401,
          statusText: 'Unauthorized',
          headers: {},
          config,
          data: { code: 40100, message: 'Unauthorized', data: null }
        }
      })
    }

    try {
      const client = createHttpClient({ baseURL: 'http://localhost:8080', storage, adapter })
      await expect(client.get('/api/users/me')).rejects.toThrow()
      expect(handler).toHaveBeenCalledTimes(1)
    } finally {
      unregister()
    }
  })
})
