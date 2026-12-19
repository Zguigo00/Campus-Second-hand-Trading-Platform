<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import TurnstileWidget from '@/components/TurnstileWidget.vue'
import { isTurnstileConfigured } from '@/components/turnstile'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()

const submitting = ref(false)
const turnstileEnabled = isTurnstileConfigured(import.meta.env.VITE_TURNSTILE_SITE_KEY)
const turnstileRef = ref<InstanceType<typeof TurnstileWidget> | null>(null)

const form = reactive({
  account: '',
  password: '',
  turnstileToken: ''
})

async function handleSubmit() {
  if (!form.account.trim() || !form.password) {
    ElMessage.warning('请填写学号/邮箱和密码')
    return
  }
  if (turnstileEnabled && !form.turnstileToken) {
    ElMessage.warning('请先完成人机安全验证')
    return
  }
  submitting.value = true
  try {
    await auth.login({
      account: form.account.trim(),
      password: form.password,
      turnstileToken: form.turnstileToken || undefined
    })
    ElMessage.success('登录成功')
    const redirect = typeof route.query.redirect === 'string' && route.query.redirect.startsWith('/') && !route.query.redirect.startsWith('//')
      ? route.query.redirect
      : '/'
    router.push(redirect)
  } catch (err: unknown) {
    turnstileRef.value?.reset()
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '登录失败，请检查账号和密码')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="auth-wrap">
    <el-card shadow="never" class="auth-card">
      <div class="auth-head">
        <h2>欢迎回来</h2>
        <p>使用学号或学院邮箱登录闲置平台</p>
      </div>
      <el-form label-position="top" @submit.prevent="handleSubmit">
        <el-form-item label="学号或学院邮箱">
          <el-input v-model="form.account" size="large" placeholder="请输入学号或邮箱" autocomplete="username" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="form.password"
            size="large"
            type="password"
            show-password
            placeholder="请输入密码"
            autocomplete="current-password"
          />
        </el-form-item>
        <TurnstileWidget ref="turnstileRef" v-model="form.turnstileToken" action="login" />
        <el-button type="primary" size="large" native-type="submit" :loading="submitting" style="width: 100%">
          登录
        </el-button>
      </el-form>
      <div class="auth-footer">
        还没有账号？<router-link to="/register" class="auth-link">去注册</router-link>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.auth-wrap {
  display: flex;
  justify-content: center;
  padding: 40px 0;
}
.auth-card {
  width: 100%;
  max-width: 400px;
}
.auth-head {
  margin-bottom: 22px;
}
.auth-head h2 {
  margin: 0;
  font-size: 22px;
  font-weight: 700;
  letter-spacing: -0.02em;
}
.auth-head p {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--campus-muted);
}
.auth-footer {
  margin-top: 18px;
  text-align: center;
  font-size: 13px;
  color: var(--campus-muted);
}
.auth-link {
  color: var(--campus-ink);
  font-weight: 600;
  text-decoration: none;
  margin-left: 4px;
}
.auth-link:hover {
  text-decoration: underline;
}
</style>
