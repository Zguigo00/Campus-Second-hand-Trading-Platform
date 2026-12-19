import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  fetchMeApi,
  loginApi,
  logoutApi,
  registerApi,
  type LoginPayload,
  type RegisterPayload,
  type UserProfile
} from '@/api/auth'
import { browserTokenStorage } from '@/api/http'

export const useAuthStore = defineStore('auth', () => {
  const user = ref<UserProfile | null>(null)
  const accessToken = ref<string | null>(browserTokenStorage.getAccessToken())

  const isAuthenticated = computed(() => Boolean(accessToken.value))
  const isAdmin = computed(() => user.value?.role === 'ADMIN')

  async function login(payload: LoginPayload) {
    const res = await loginApi(payload)
    browserTokenStorage.setTokens(res.accessToken, res.refreshToken)
    accessToken.value = res.accessToken
    user.value = res.user
  }

  async function register(payload: RegisterPayload) {
    const res = await registerApi(payload)
    browserTokenStorage.setTokens(res.accessToken, res.refreshToken)
    accessToken.value = res.accessToken
    user.value = res.user
  }

  async function loadProfile() {
    if (!browserTokenStorage.getAccessToken()) {
      user.value = null
      accessToken.value = null
      return
    }
    try {
      user.value = await fetchMeApi()
      accessToken.value = browserTokenStorage.getAccessToken()
    } catch {
      browserTokenStorage.clear()
      user.value = null
      accessToken.value = null
    }
  }

  function clearLocalSession() {
    browserTokenStorage.clear()
    user.value = null
    accessToken.value = null
  }

  async function logout() {
    try {
      await logoutApi(browserTokenStorage.getRefreshToken())
    } catch {
      // Even if access token expired (401), local session must still be cleared
    } finally {
      clearLocalSession()
    }
  }

  return {
    user,
    accessToken,
    isAuthenticated,
    isAdmin,
    login,
    register,
    loadProfile,
    clearLocalSession,
    logout
  }
})
