<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  CONDITION_LABELS,
  STATUS_LABELS,
  fetchItemDetailApi,
  offShelfItemApi,
  onShelfItemApi,
  type ItemDetail
} from '@/api/items'
import { fetchBootstrapReference, type BootstrapReference } from '@/api/reference'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const loading = ref(false)
const item = ref<ItemDetail | null>(null)
const activeImage = ref('')
const reference = ref<BootstrapReference>({ colleges: [], categories: [], pickupPoints: [] })

const isOwner = computed(() => Boolean(auth.user && item.value && auth.user.id === item.value.sellerId))

const collegeName = computed(
  () => reference.value.colleges.find((c) => c.id === item.value?.collegeId)?.name || '学院'
)
const categoryName = computed(
  () => reference.value.categories.find((c) => c.id === item.value?.categoryId)?.name || '分类'
)
const pickupName = computed(
  () => reference.value.pickupPoints.find((p) => p.id === item.value?.pickupPointId)?.name || '校内自提点'
)

async function loadDetail() {
  const id = Number(route.params.id)
  if (!Number.isFinite(id) || id <= 0) {
    ElMessage.error('商品编号无效')
    router.replace({ name: 'home' })
    return
  }
  loading.value = true
  try {
    const [detail, refData] = await Promise.all([
      fetchItemDetailApi(id),
      fetchBootstrapReference().catch(() => ({ colleges: [], categories: [], pickupPoints: [] }))
    ])
    item.value = detail
    reference.value = refData
    activeImage.value = detail.imageUrls[0] || ''
  } catch (err: unknown) {
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '商品不存在或已下架')
    router.replace({ name: 'home' })
  } finally {
    loading.value = false
  }
}

async function handleToggleShelf() {
  if (!item.value) return
  try {
    if (item.value.status === 'ON_SALE') {
      await offShelfItemApi(item.value.id)
      ElMessage.success('已下架')
    } else {
      await onShelfItemApi(item.value.id)
      ElMessage.success('已重新上架')
    }
    await loadDetail()
  } catch (err: unknown) {
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '操作失败')
  }
}

onMounted(loadDetail)
</script>

<template>
  <div v-loading="loading">
    <el-button text @click="router.back()" class="mb-12">← 返回列表</el-button>

    <el-card v-if="item" shadow="never">
      <el-row :gutter="24">
        <el-col :xs="24" :md="11">
          <div class="main-img">
            <img v-if="activeImage" :src="activeImage" :alt="item.title" />
          </div>
          <div v-if="item.imageUrls.length > 1" class="thumbs">
            <img
              v-for="url in item.imageUrls"
              :key="url"
              :src="url"
              :class="{ active: url === activeImage }"
              @click="activeImage = url"
            />
          </div>
        </el-col>

        <el-col :xs="24" :md="13">
          <div class="status-line">
            <el-tag :type="item.status === 'ON_SALE' ? 'success' : 'info'">
              {{ STATUS_LABELS[item.status] }}
            </el-tag>
            <el-tag effect="plain">{{ CONDITION_LABELS[item.itemCondition] }}</el-tag>
            <span class="views">{{ item.viewCount }} 次浏览</span>
          </div>

          <h1 class="detail-title">{{ item.title }}</h1>

          <div class="price-box">
            <span class="price">¥{{ item.price }}</span>
            <span v-if="item.originalPrice" class="orig-price">原价 ¥{{ item.originalPrice }}</span>
            <span class="meetup-note">站外线下当面验货交易</span>
          </div>

          <el-descriptions :column="1" border class="mt-16">
            <el-descriptions-item label="分类 / 学院">{{ categoryName }} · {{ collegeName }}</el-descriptions-item>
            <el-descriptions-item label="校内自提点">{{ pickupName }}</el-descriptions-item>
            <el-descriptions-item label="剩余库存">
              {{ item.stock }} 件
              <span v-if="item.lockedStock > 0" class="muted">（另有 {{ item.lockedStock }} 件已锁单面交中）</span>
            </el-descriptions-item>
            <el-descriptions-item label="卖家信息">
              {{ item.sellerNickname || '校内同学' }} · 信用分 {{ item.sellerCreditScore ?? 100 }}
            </el-descriptions-item>
          </el-descriptions>

          <div class="actions mt-16">
            <template v-if="isOwner">
              <el-button
                type="primary"
                @click="router.push({ name: 'item-edit', params: { id: item.id } })"
                :disabled="item.status === 'SOLD' || item.status === 'REMOVED'"
              >
                编辑商品
              </el-button>
              <el-button
                v-if="item.status === 'ON_SALE' || item.status === 'OFF_SHELF'"
                @click="handleToggleShelf"
              >
                {{ item.status === 'ON_SALE' ? '下架' : '重新上架' }}
              </el-button>
            </template>
            <template v-else>
              <el-button type="primary" size="large" disabled>
                预订锁单面交（Phase 3 订单并发模块上线）
              </el-button>
            </template>
          </div>
        </el-col>
      </el-row>

      <el-divider />
      <h3>商品详情描述</h3>
      <p class="desc-text">{{ item.description }}</p>
    </el-card>
  </div>
</template>

<style scoped>
.mb-12 { margin-bottom: 12px; }
.mt-16 { margin-top: 16px; }
.main-img {
  aspect-ratio: 4 / 3;
  background: #f1f5f9;
  border-radius: 8px;
  overflow: hidden;
}
.main-img img {
  width: 100%;
  height: 100%;
  object-fit: contain;
}
.thumbs {
  margin-top: 10px;
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.thumbs img {
  width: 64px;
  height: 64px;
  object-fit: cover;
  border-radius: 6px;
  cursor: pointer;
  border: 2px solid transparent;
}
.thumbs img.active {
  border-color: var(--campus-primary);
}
.status-line {
  display: flex;
  align-items: center;
  gap: 8px;
}
.views {
  margin-left: auto;
  font-size: 13px;
  color: var(--campus-muted);
}
.detail-title {
  margin: 12px 0;
  font-size: 22px;
}
.price-box {
  display: flex;
  align-items: baseline;
  gap: 12px;
  background: #fef2f2;
  padding: 12px 16px;
  border-radius: 8px;
}
.price {
  color: #dc2626;
  font-size: 28px;
  font-weight: 700;
}
.orig-price {
  color: var(--campus-muted);
  text-decoration: line-through;
  font-size: 14px;
}
.meetup-note {
  margin-left: auto;
  font-size: 12px;
  color: #991b1b;
}
.muted {
  color: var(--campus-muted);
  font-size: 12px;
}
.actions {
  display: flex;
  gap: 12px;
}
.desc-text {
  white-space: pre-wrap;
  line-height: 1.7;
  color: var(--campus-ink);
}
</style>
