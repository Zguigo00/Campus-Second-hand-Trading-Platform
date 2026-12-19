<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()

const positiveRate = computed(() => {
  if (!auth.user || auth.user.totalReviews === 0) return '暂无评价'
  return `${Math.round((auth.user.positiveReviews * 1000) / auth.user.totalReviews) / 10}%`
})

onMounted(() => {
  if (!auth.user) {
    auth.loadProfile()
  }
})
</script>

<template>
  <div v-if="auth.user" class="profile-wrap">
    <el-card shadow="never">
      <div class="profile-hero">
        <div class="avatar-circle">{{ auth.user.nickname.charAt(0).toUpperCase() }}</div>
        <div>
          <div class="name-row">
            <h2>{{ auth.user.nickname }}</h2>
            <span class="role-badge">{{ auth.user.role === 'ADMIN' ? '管理员' : '认证学生' }}</span>
          </div>
          <p class="sub-info">{{ auth.user.studentNo }} · {{ auth.user.email }}</p>
        </div>
      </div>

      <div class="kpi-grid">
        <div class="kpi-tile">
          <div class="kpi-label">信用分</div>
          <div class="kpi-value">{{ auth.user.creditScore }}</div>
        </div>
        <div class="kpi-tile">
          <div class="kpi-label">好评率</div>
          <div class="kpi-value">{{ positiveRate }}</div>
        </div>
        <div class="kpi-tile">
          <div class="kpi-label">累计评价</div>
          <div class="kpi-value">{{ auth.user.positiveReviews }} / {{ auth.user.totalReviews }}</div>
        </div>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.profile-wrap {
  max-width: 720px;
  margin: 0 auto;
}
.profile-hero {
  display: flex;
  align-items: center;
  gap: 18px;
}
.avatar-circle {
  width: 60px;
  height: 60px;
  border-radius: 50%;
  background: var(--campus-primary);
  color: #ffffff;
  font-size: 24px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.name-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.name-row h2 {
  margin: 0;
  font-size: 20px;
  font-weight: 700;
}
.role-badge {
  font-size: 11px;
  font-weight: 500;
  padding: 2px 9px;
  border-radius: 999px;
  background: var(--campus-subtle);
  color: var(--campus-secondary);
}
.sub-info {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--campus-muted);
}
.kpi-grid {
  margin-top: 24px;
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 12px;
}
.kpi-tile {
  padding: 16px;
  border-radius: var(--campus-radius-md);
  background: var(--campus-subtle);
}
.kpi-label {
  font-size: 12px;
  color: var(--campus-muted);
}
.kpi-value {
  margin-top: 6px;
  font-size: 22px;
  font-weight: 700;
  color: var(--campus-ink);
  font-variant-numeric: tabular-nums;
}
@media (max-width: 600px) {
  .kpi-grid {
    grid-template-columns: 1fr;
  }
}
</style>
