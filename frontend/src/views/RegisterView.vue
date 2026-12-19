<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import TurnstileWidget from '@/components/TurnstileWidget.vue'
import { isTurnstileConfigured } from '@/components/turnstile'

const router = useRouter()
const auth = useAuthStore()

const submitting = ref(false)
const turnstileEnabled = isTurnstileConfigured(import.meta.env.VITE_TURNSTILE_SITE_KEY)
const turnstileRef = ref<InstanceType<typeof TurnstileWidget> | null>(null)

const form = reactive({
  studentNo: '',
  email: '',
  nickname: '',
  password: '',
  turnstileToken: ''
})

async function handleSubmit() {
  if (!form.studentNo.trim() || !form.email.trim() || !form.nickname.trim() || form.password.length < 8) {
    ElMessage.warning('请完整填写必填项（密码至少 8 位）')
    return
  }
  if (turnstileEnabled && !form.turnstileToken) {
    ElMessage.warning('请先完成人机安全验证')
    return
  }
  submitting.value = true
  try {
    await auth.register({
      studentNo: form.studentNo.trim(),
      email: form.email.trim(),
      nickname: form.nickname.trim(),
      password: form.password,
      turnstileToken: form.turnstileToken || undefined
    })
    ElMessage.success('注册成功')
    router.push({ name: 'profile' })
  } catch (err: unknown) {
    turnstileRef.value?.reset()
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '注册失败')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="auth-wrap">
    <el-card shadow="never" class="auth-card">
      <div class="auth-head">
        <h2>创建账号</h2>
        <p>加入校园二手平台，轻松校内面交</p>
      </div>
      <el-form label-position="top" @submit.prevent="handleSubmit">
        <el-form-item label="学号" required>
          <el-input v-model="form.studentNo" placeholder="例如 202401001" />
        </el-form-item>
        <el-form-item label="邮箱" required>
          <el-input v-model="form.email" placeholder="name@campus.edu.cn" />
        </el-form-item>
        <el-form-item label="昵称" required>
          <el-input v-model="form.nickname" placeholder="显示给同学的昵称" />
        </el-form-item>
        <el-form-item label="密码（至少 8 位）" required>
          <el-input v-model="form.password" type="password" show-password />
        </el-form-item>
        <TurnstileWidget ref="turnstileRef" v-model="form.turnstileToken" action="register" />
        <el-button type="primary" size="large" native-type="submit" :loading="submitting" style="width: 100%">
          立即注册
        </el-button>
      </el-form>
      <div class="auth-footer">
        已有账号？<router-link to="/login" class="auth-link">去登录</router-link>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.auth-wrap {
  display: flex;
  justify-content: center;
  padding: 24px 0;
}
.auth-card {
  width: 100%;
  max-width: 440px;
}
.auth-head {
  margin-bottom: 20px;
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
