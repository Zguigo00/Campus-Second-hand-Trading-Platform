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
  filters.condition = undefined
  filters.minPrice = undefined
  filters.maxPrice = undefined
  filters.sort = 'LATEST'
  filters.page = 1
  loadItems()
}

function collegeName(id: number | null) {
  if (!id) return ''
  return reference.value.colleges.find((c) => c.id === id)?.name || ''
}

function pickupName(id: number | null) {
  if (!id) return ''
  return reference.value.pickupPoints.find((p) => p.id === id)?.name || ''
}

function itemMetaText(item: ItemSummary) {
  const parts = [collegeName(item.collegeId), pickupName(item.pickupPointId)].filter(Boolean)
  return parts.length ? parts.join(' · ') : '私聊约定面交'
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
  <section class="intro-header">
    <div>
      <h1 class="intro-title">学院闲置广场</h1>
      <p class="intro-desc">同校闲置好物 · 线上锁单，约定校内自提点当面验货交易</p>
    </div>
    <el-button type="primary" size="large" round @click="router.push({ name: 'publish' })">
      + 发布闲置
    </el-button>
  </section>

  <el-alert v-if="loadError" :title="loadError" type="info" show-icon class="mt-16" />

  <div v-if="announcements.length" class="notice-stack">
    <div v-for="ann in announcements.slice(0, 2)" :key="ann.id" class="notice-pill">
      <span class="notice-tag">{{ ann.pinned ? '置顶' : '公告' }}</span>
      <strong class="notice-title">{{ ann.title }}</strong>
      <span class="notice-content">{{ ann.content }}</span>
    </div>
  </div>

  <section class="filter-bar">
    <div class="filter-row">
      <el-input
        v-model="filters.keyword"
        placeholder="搜索教材、数码、宿舍好物..."
        clearable
        class="search-input"
        @keyup.enter="handleSearch"
        @clear="handleSearch"
      />
      <el-select v-model="filters.categoryId" placeholder="全部分类" clearable @change="handleSearch">
        <el-option v-for="c in reference.categories" :key="c.id" :label="c.name" :value="c.id" />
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

    <div class="filter-subrow">
      <div class="price-range">
        <span class="range-label">价格</span>
        <el-input-number
          v-model="filters.minPrice"
          :min="0"
          :controls="false"
          placeholder="最低 ¥"
          size="small"
          class="price-num"
        />
        <span class="range-sep">—</span>
        <el-input-number
          v-model="filters.maxPrice"
          :min="0"
          :controls="false"
          placeholder="最高 ¥"
          size="small"
          class="price-num"
        />
      </div>
      <div class="btn-group">
        <el-button size="small" text @click="resetFilters">重置</el-button>
        <el-button size="small" type="primary" @click="handleSearch">应用筛选</el-button>
      </div>
    </div>
  </section>

  <section v-if="hotItems.length" class="section-block">
    <div class="section-head">
      <h2 class="section-title">热门关注</h2>
      <span class="section-note">按校内浏览热度推荐</span>
    </div>
    <div class="item-grid">
      <article
        v-for="item in hotItems"
        :key="'hot-' + item.id"
        class="item-card"
        @click="router.push({ name: 'item-detail', params: { id: item.id } })"
      >
        <div class="cover-box">
          <img v-if="item.coverImageUrl" :src="item.coverImageUrl" :alt="item.title" loading="lazy" />
          <div v-else class="cover-placeholder">暂无图片</div>
          <span class="hot-badge">{{ item.viewCount }} 浏览</span>
        </div>
        <div class="item-body">
          <h3 class="item-title">{{ item.title }}</h3>
          <div class="price-row">
            <span class="price"><small>¥</small>{{ item.price }}</span>
            <span v-if="item.originalPrice" class="orig-price">¥{{ item.originalPrice }}</span>
          </div>
          <div class="meta-row">
            <span class="cond-pill">{{ CONDITION_LABELS[item.itemCondition] }}</span>
            <span class="meta-text">{{ pickupName(item.pickupPointId) || '私聊约定面交' }}</span>
          </div>
        </div>
      </article>
    </div>
  </section>

  <section class="section-block" v-loading="loading">
    <div class="section-head">
      <h2 class="section-title">全部在售</h2>
      <span class="section-note">共 {{ total }} 件</span>
    </div>

    <div v-if="items.length" class="item-grid">
      <article
        v-for="item in items"
        :key="item.id"
        class="item-card"
        @click="router.push({ name: 'item-detail', params: { id: item.id } })"
      >
        <div class="cover-box">
          <img v-if="item.coverImageUrl" :src="item.coverImageUrl" :alt="item.title" loading="lazy" />
          <div v-else class="cover-placeholder">暂无图片</div>
        </div>
        <div class="item-body">
          <h3 class="item-title">{{ item.title }}</h3>
          <div class="price-row">
            <span class="price"><small>¥</small>{{ item.price }}</span>
            <span v-if="item.originalPrice" class="orig-price">¥{{ item.originalPrice }}</span>
          </div>
          <div class="meta-row">
            <span class="cond-pill">{{ CONDITION_LABELS[item.itemCondition] }}</span>
            <span class="meta-text">{{ itemMetaText(item) }}</span>
          </div>
        </div>
      </article>
    </div>

    <div v-else class="empty-panel">
      <el-empty description="暂无符合条件的在售闲置，去发布第一件吧" />
    </div>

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
.intro-header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  padding: 6px 0 20px;
}
.intro-title {
  margin: 0;
  font-size: 28px;
  font-weight: 700;
  letter-spacing: -0.025em;
  color: var(--campus-ink);
  line-height: 1.25;
}
.intro-desc {
  margin: 6px 0 0;
  font-size: 14px;
  color: var(--campus-muted);
}
.mt-16 {
  margin-top: 16px;
}
.notice-stack {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-bottom: 16px;
}
.notice-pill {
  display: flex;
  align-items: baseline;
  gap: 10px;
  padding: 11px 16px;
  border-radius: var(--campus-radius-md);
  background: #ffffff;
  border: 1px solid var(--campus-border);
  font-size: 13px;
  flex-wrap: wrap;
}
.notice-tag {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--campus-subtle);
  color: var(--campus-ink);
}
.notice-title {
  color: var(--campus-ink);
}
.notice-content {
  color: var(--campus-muted);
}
.filter-bar {
  background: var(--campus-surface);
  border: 1px solid var(--campus-border);
  border-radius: var(--campus-radius-lg);
  padding: 16px;
  box-shadow: var(--campus-shadow-sm);
}
.filter-row {
  display: grid;
  grid-template-columns: 1.6fr 1fr 1fr 1fr;
  gap: 10px;
}
.filter-subrow {
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px solid var(--campus-border);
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
}
.range-label {
  font-size: 13px;
  color: var(--campus-muted);
}
.range-sep {
  color: #a1a1aa;
  font-size: 12px;
}
.price-num {
  width: 104px;
}
.btn-group {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.section-block {
  margin-top: 32px;
}
.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 16px;
}
.section-title {
  margin: 0;
  font-size: 17px;
  font-weight: 600;
  letter-spacing: -0.01em;
  color: var(--campus-ink);
}
.section-note {
  font-size: 12px;
  color: var(--campus-muted);
}
.item-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(244px, 1fr));
  gap: 20px;
}
.item-card {
  background: var(--campus-surface);
  border: 1px solid var(--campus-border);
  border-radius: var(--campus-radius-lg);
  overflow: hidden;
  cursor: pointer;
  transition: transform 0.2s ease, box-shadow 0.2s ease, border-color 0.2s ease;
}
.item-card:hover {
  transform: translateY(-3px);
  box-shadow: var(--campus-shadow-md);
  border-color: var(--campus-border-strong);
}
.cover-box {
  position: relative;
  aspect-ratio: 4 / 3;
  background: var(--campus-subtle);
  overflow: hidden;
}
.cover-box img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform 0.35s ease;
}
.item-card:hover .cover-box img {
  transform: scale(1.03);
}
.cover-placeholder {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #a1a1aa;
  font-size: 13px;
}
.hot-badge {
  position: absolute;
  top: 10px;
  left: 10px;
  background: rgba(24, 24, 27, 0.72);
  backdrop-filter: blur(8px);
  color: #ffffff;
  font-size: 11px;
  font-weight: 500;
  padding: 3px 9px;
  border-radius: 999px;
}
.item-body {
  padding: 14px 16px 16px;
}
.item-title {
  margin: 0;
  font-weight: 600;
  font-size: 15px;
  line-height: 1.45;
  color: var(--campus-ink);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  min-height: 43px;
}
.price-row {
  margin-top: 10px;
  display: flex;
  align-items: baseline;
  gap: 8px;
  font-variant-numeric: tabular-nums;
}
.price {
  color: var(--campus-ink);
  font-size: 20px;
  font-weight: 700;
  letter-spacing: -0.02em;
}
.price small {
  font-size: 13px;
  font-weight: 600;
  margin-right: 1px;
}
.orig-price {
  color: #a1a1aa;
  font-size: 12px;
  text-decoration: line-through;
}
.meta-row {
  margin-top: 10px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.cond-pill {
  font-size: 11px;
  font-weight: 500;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--campus-subtle);
  color: var(--campus-secondary);
  flex-shrink: 0;
}
.meta-text {
  font-size: 12px;
  color: var(--campus-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.empty-panel {
  background: var(--campus-surface);
  border: 1px solid var(--campus-border);
  border-radius: var(--campus-radius-lg);
  padding: 24px;
}
.pager-wrap {
  margin-top: 28px;
  display: flex;
  justify-content: center;
}
@media (max-width: 768px) {
  .intro-title {
    font-size: 22px;
  }
  .filter-row {
    grid-template-columns: 1fr 1fr;
  }
  .search-input {
    grid-column: 1 / -1;
  }
  .item-grid {
    grid-template-columns: repeat(auto-fill, minmax(168px, 1fr));
    gap: 12px;
  }
}
</style>
