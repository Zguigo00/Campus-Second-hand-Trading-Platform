<script setup lang="ts">
import { onMounted } from 'vue'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()

onMounted(() => {
  if (!auth.user) {
    auth.loadProfile()
  }
})
</script>

<template>
  <el-card shadow="never" v-if="auth.user">
    <template #header><strong>个人中心</strong></template>
    <el-descriptions :column="2" border>
      <el-descriptions-item label="昵称">{{ auth.user.nickname }}</el-descriptions-item>
      <el-descriptions-item label="学号">{{ auth.user.studentNo }}</el-descriptions-item>
      <el-descriptions-item label="邮箱">{{ auth.user.email }}</el-descriptions-item>
      <el-descriptions-item label="角色">{{ auth.user.role }}</el-descriptions-item>
      <el-descriptions-item label="信用分">{{ auth.user.creditScore }}</el-descriptions-item>
      <el-descriptions-item label="评价数">
        {{ auth.user.positiveReviews }} 好评 / {{ auth.user.totalReviews }} 总评
      </el-descriptions-item>
    </el-descriptions>
  </el-card>
</template>
