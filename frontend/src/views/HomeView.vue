<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { fetchBootstrapReference, type BootstrapReference } from '@/api/reference'

const loading = ref(false)
const loadError = ref('')
const reference = ref<BootstrapReference>({
  colleges: [],
  categories: [],
  pickupPoints: []
})

onMounted(async () => {
  loading.value = true
  try {
    reference.value = await fetchBootstrapReference()
  } catch {
    loadError.value = '暂未连接到后端服务，启动后将自动加载学院与商品分类数据。'
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <section class="hero-card">
    <h1>学院闲置交易 · 校内自提面交</h1>
    <p>面向学院同学的二手教材、数码与宿舍好物平台：线上锁单，约定校内自提点当面验货交易。</p>
  </section>

  <el-alert v-if="loadError" :title="loadError" type="info" show-icon class="mt-16" />

  <el-row :gutter="16" class="mt-16" v-loading="loading">
    <el-col :xs="24" :md="8">
      <el-card shadow="never">
        <template #header>覆盖学院</template>
        <div class="tag-wrap">
          <el-tag v-for="c in reference.colleges" :key="c.id" effect="plain">{{ c.name }}</el-tag>
          <span v-if="!reference.colleges.length" class="muted">暂无数据</span>
        </div>
      </el-card>
    </el-col>
    <el-col :xs="24" :md="8">
      <el-card shadow="never">
        <template #header>闲置分类</template>
        <div class="tag-wrap">
          <el-tag v-for="cat in reference.categories" :key="cat.id" type="success" effect="plain">
            {{ cat.name }}
          </el-tag>
          <span v-if="!reference.categories.length" class="muted">暂无数据</span>
        </div>
      </el-card>
    </el-col>
    <el-col :xs="24" :md="8">
      <el-card shadow="never">
        <template #header>推荐校内自提点</template>
        <div class="tag-wrap">
          <el-tag v-for="p in reference.pickupPoints" :key="p.id" type="warning" effect="plain">
            {{ p.name }}
          </el-tag>
          <span v-if="!reference.pickupPoints.length" class="muted">暂无数据</span>
        </div>
      </el-card>
    </el-col>
  </el-row>

  <el-card shadow="never" class="mt-16">
    <template #header>最新在售闲置</template>
    <el-empty description="商品发布与多维检索模块将在下一阶段上线" />
  </el-card>
</template>

<style scoped>
.hero-card {
  background: linear-gradient(135deg, #1d4ed8, #2563eb);
  color: #fff;
  padding: 28px 24px;
  border-radius: 12px;
}
.hero-card h1 {
  margin: 0 0 8px;
  font-size: 24px;
}
.hero-card p {
  margin: 0;
  opacity: 0.92;
  font-size: 14px;
}
.mt-16 {
  margin-top: 16px;
}
.tag-wrap {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.muted {
  color: var(--campus-muted);
  font-size: 13px;
}
</style>
