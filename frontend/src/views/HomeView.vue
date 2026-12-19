<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  fetchAnnouncementsApi,
  fetchBootstrapReference,
  type AnnouncementItem,
  type BootstrapReference
} from '@/api/reference'
import {
  CONDITION_LABELS,
  fetchHotItemsApi,
  searchItemsApi,
  type ItemCondition,
  type ItemSortBy,
  type ItemSummary
} from '@/api/items'

const router = useRouter()

const loading = ref(false)
const loadError = ref('')
const reference = ref<BootstrapReference>({ colleges: [], categories: [], pickupPoints: [] })
const announcements = ref<AnnouncementItem[]>([])
const hotItems = ref<ItemSummary[]>([])
const items = ref<ItemSummary[]>([])
const total = ref(0)

const filters = reactive({
  keyword: '',
  categoryId: undefined as number | undefined,
  collegeId: undefined as number | undefined,
  pickupPointId: undefined as number | undefined,
  condition: undefined as ItemCondition | undefined,
  minPrice: undefined as number | undefined,
  maxPrice: undefined as number | undefined,
  sort: 'LATEST' as ItemSortBy,
  page: 1,
  size: 12
})

const conditionOptions = Object.entries(CONDITION_LABELS) as [ItemCondition, string][]

async function loadItems() {
  loading.value = true
  try {
    const res = await searchItemsApi({
      keyword: filters.keyword.trim() || undefined,
      categoryId: filters.categoryId,
      collegeId: filters.collegeId,
      pickupPointId: filters.pickupPointId,
      condition: filters.condition,
      minPrice: filters.minPrice,
      maxPrice: filters.maxPrice,
      sort: filters.sort,
      page: filters.page,
      size: filters.size
    })
    items.value = res.records
    total.value = res.total
    loadError.value = ''
  } catch {
    loadError.value = '暂未连接到后端服务，启动后将自动加载商品与分类数据。'
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  filters.page = 1
  loadItems()
}

function resetFilters() {
  filters.keyword = ''
  filters.categoryId = undefined
  filters.collegeId = undefined
  filters.pickupPointId = undefined
  filters.condition = undefined
  filters.minPrice = undefined
  filters.maxPrice = undefined
  filters.sort = 'LATEST'
  filters.page = 1
  loadItems()
}

function collegeName(id: number) {
  return reference.value.colleges.find((c) => c.id === id)?.name || '本院'
}

function pickupName(id: number) {
  return reference.value.pickupPoints.find((p) => p.id === id)?.name || '校内自提'
}

onMounted(async () => {
  void fetchAnnouncementsApi()
    .then((res) => {
      announcements.value = res
    })
    .catch(() => {})
  try {
    const [refRes, hotRes] = await Promise.all([fetchBootstrapReference(), fetchHotItemsApi(4)])
    reference.value = refRes
    hotItems.value = hotRes
  } catch {
    // Error handled gracefully by loadItems
  }
  await loadItems()
})
</script>

<template>
  <section class="hero-card">
    <div>
      <h1>学院闲置交易 · 校内自提面交</h1>
      <p>面向学院同学的二手教材、数码与宿舍好物平台：线上标价锁单，约定校内自提点当面验货交易。</p>
    </div>
    <el-button type="warning" size="large" @click="router.push({ name: 'publish' })">
      发布我的闲置
    </el-button>
  </section>

  <el-alert v-if="loadError" :title="loadError" type="info" show-icon class="mt-16" />

  <el-alert
    v-for="ann in announcements.slice(0, 2)"
    :key="ann.id"
    type="warning"
    show-icon
    :closable="false"
    :title="`${ann.pinned ? '【置顶公告】' : '【校内公告】'}${ann.title}`"
    :description="ann.content"
    class="mt-16"
  />

  <el-card shadow="never" class="mt-16">
    <div class="filter-grid">
      <el-input
        v-model="filters.keyword"
        placeholder="搜索教材、数码、宿舍用品..."
        clearable
        @keyup.enter="handleSearch"
      />
      <el-select v-model="filters.categoryId" placeholder="全部分类" clearable @change="handleSearch">
        <el-option v-for="c in reference.categories" :key="c.id" :label="c.name" :value="c.id" />
      </el-select>
      <el-select v-model="filters.collegeId" placeholder="全部学院" clearable @change="handleSearch">
        <el-option v-for="c in reference.colleges" :key="c.id" :label="c.name" :value="c.id" />
      </el-select>
      <el-select v-model="filters.pickupPointId" placeholder="校内自提点" clearable @change="handleSearch">
        <el-option v-for="p in reference.pickupPoints" :key="p.id" :label="p.name" :value="p.id" />
      </el-select>
      <el-select v-model="filters.condition" placeholder="全部成色" clearable @change="handleSearch">
        <el-option v-for="[k, label] in conditionOptions" :key="k" :label="label" :value="k" />
      </el-select>
      <el-select v-model="filters.sort" @change="handleSearch">
        <el-option label="最新发布" value="LATEST" />
        <el-option label="热度最高" value="HOT" />
        <el-option label="价格从低到高" value="PRICE_ASC" />
        <el-option label="价格从高到低" value="PRICE_DESC" />
      </el-select>
    </div>
    <div class="filter-actions">
      <div class="price-range">
        <span>价格区间：</span>
        <el-input-number v-model="filters.minPrice" :min="0" :controls="false" placeholder="最低" size="small" />
        <span>-</span>
        <el-input-number v-model="filters.maxPrice" :min="0" :controls="false" placeholder="最高" size="small" />
      </div>
      <div class="btn-group">
        <el-button size="small" @click="resetFilters">重置</el-button>
        <el-button size="small" type="primary" @click="handleSearch">筛选</el-button>
      </div>
    </div>
  </el-card>

  <section v-if="hotItems.length" class="mt-16">
    <h2 class="section-title">学院热门关注</h2>
    <div class="item-grid">
      <el-card
        v-for="item in hotItems"
        :key="'hot-' + item.id"
        shadow="hover"
        class="item-card"
        @click="router.push({ name: 'item-detail', params: { id: item.id } })"
      >
        <div class="cover-box">
          <img v-if="item.coverImageUrl" :src="item.coverImageUrl" :alt="item.title" />
          <div v-else class="cover-placeholder">暂无图片</div>
          <span class="hot-badge">热门 · {{ item.viewCount }} 浏览</span>
        </div>
        <div class="item-body">
          <div class="item-title">{{ item.title }}</div>
          <div class="price-row">
            <span class="price">¥{{ item.price }}</span>
            <span v-if="item.originalPrice" class="orig-price">¥{{ item.originalPrice }}</span>
          </div>
          <div class="meta-row">
            <el-tag size="small" effect="plain">{{ CONDITION_LABELS[item.itemCondition] }}</el-tag>
            <span class="meta-text">{{ pickupName(item.pickupPointId) }}</span>
          </div>
        </div>
      </el-card>
    </div>
  </section>

  <section class="mt-16" v-loading="loading">
    <h2 class="section-title">在售闲置（共 {{ total }} 件）</h2>
    <div v-if="items.length" class="item-grid">
      <el-card
        v-for="item in items"
        :key="item.id"
        shadow="hover"
        class="item-card"
        @click="router.push({ name: 'item-detail', params: { id: item.id } })"
      >
        <div class="cover-box">
          <img v-if="item.coverImageUrl" :src="item.coverImageUrl" :alt="item.title" />
          <div v-else class="cover-placeholder">暂无图片</div>
        </div>
        <div class="item-body">
          <div class="item-title">{{ item.title }}</div>
          <div class="price-row">
            <span class="price">¥{{ item.price }}</span>
            <span v-if="item.originalPrice" class="orig-price">¥{{ item.originalPrice }}</span>
          </div>
          <div class="meta-row">
            <el-tag size="small" effect="plain">{{ CONDITION_LABELS[item.itemCondition] }}</el-tag>
            <span class="meta-text">{{ collegeName(item.collegeId) }} · {{ pickupName(item.pickupPointId) }}</span>
          </div>
        </div>
      </el-card>
    </div>
    <el-card v-else shadow="never">
      <el-empty description="暂无符合条件的在售闲置，去发布第一件吧" />
    </el-card>

    <div v-if="total > filters.size" class="pager-wrap">
      <el-pagination
        v-model:current-page="filters.page"
        :page-size="filters.size"
        :total="total"
        layout="prev, pager, next"
        @current-change="loadItems"
      />
    </div>
  </section>
</template>

<style scoped>
.hero-card {
  background: linear-gradient(135deg, #1d4ed8, #2563eb);
  color: #fff;
  padding: 26px 24px;
  border-radius: 12px;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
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
.section-title {
  margin: 0 0 12px;
  font-size: 18px;
}
.filter-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
  gap: 12px;
}
.filter-actions {
  margin-top: 12px;
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
}
.price-range {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--campus-muted);
}
.btn-group {
  display: inline-flex;
  gap: 8px;
}
.item-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 16px;
}
.item-card {
  cursor: pointer;
}
.item-card :deep(.el-card__body) {
  padding: 0;
}
.cover-box {
  position: relative;
  aspect-ratio: 4 / 3;
  background: #f1f5f9;
  overflow: hidden;
}
.cover-box img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.cover-placeholder {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--campus-muted);
  font-size: 13px;
}
.hot-badge {
  position: absolute;
  top: 8px;
  left: 8px;
  background: rgba(234, 88, 12, 0.92);
  color: #fff;
  font-size: 12px;
  padding: 2px 8px;
  border-radius: 999px;
}
.item-body {
  padding: 12px;
}
.item-title {
  font-weight: 600;
  font-size: 15px;
  line-height: 1.4;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  min-height: 42px;
}
.price-row {
  margin-top: 8px;
  display: flex;
  align-items: baseline;
  gap: 8px;
}
.price {
  color: #dc2626;
  font-size: 20px;
  font-weight: 700;
}
.orig-price {
  color: var(--campus-muted);
  font-size: 12px;
  text-decoration: line-through;
}
.meta-row {
  margin-top: 8px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.meta-text {
  font-size: 12px;
  color: var(--campus-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pager-wrap {
  margin-top: 20px;
  display: flex;
  justify-content: center;
}
</style>
