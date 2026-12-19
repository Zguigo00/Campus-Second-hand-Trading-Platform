<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  STATUS_LABELS,
  fetchMyItemsApi,
  offShelfItemApi,
  onShelfItemApi,
  type ItemStatus,
  type ItemSummary
} from '@/api/items'

const router = useRouter()
const loading = ref(false)
const statusFilter = ref<ItemStatus | undefined>(undefined)
const page = ref(1)
const size = 12
const total = ref(0)
const items = ref<ItemSummary[]>([])

async function loadMyItems() {
  loading.value = true
  try {
    const res = await fetchMyItemsApi({ status: statusFilter.value, page: page.value, size })
    items.value = res.records
    total.value = res.total
  } catch {
    ElMessage.error('加载我的闲置列表失败')
  } finally {
    loading.value = false
  }
}

async function toggleShelf(item: ItemSummary) {
  try {
    if (item.status === 'ON_SALE') {
      await offShelfItemApi(item.id)
      ElMessage.success('已下架')
    } else {
      await onShelfItemApi(item.id)
      ElMessage.success('已重新上架')
    }
    await loadMyItems()
  } catch (err: unknown) {
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '操作失败')
  }
}

onMounted(loadMyItems)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="header-row">
        <strong>我发布的闲置</strong>
        <div class="header-actions">
          <el-select v-model="statusFilter" placeholder="全部状态" clearable size="small" @change="loadMyItems" style="width: 130px">
            <el-option v-for="(label, key) in STATUS_LABELS" :key="key" :label="label" :value="key" />
          </el-select>
          <el-button type="primary" size="small" @click="router.push({ name: 'publish' })">
            发布新闲置
          </el-button>
        </div>
      </div>
    </template>

    <el-table v-if="items.length" :data="items" stripe>
      <el-table-column label="商品" min-width="220">
        <template #default="{ row }">
          <router-link :to="{ name: 'item-detail', params: { id: row.id } }" class="item-link">
            {{ row.title }}
          </router-link>
        </template>
      </el-table-column>
      <el-table-column label="标价" width="100">
        <template #default="{ row }">¥{{ row.price }}</template>
      </el-table-column>
      <el-table-column label="库存 / 锁定" width="120">
        <template #default="{ row }">{{ row.stock }} / {{ row.lockedStock }}</template>
      </el-table-column>
      <el-table-column label="状态" width="110">
        <template #default="{ row }">
          <el-tag size="small" :type="row.status === 'ON_SALE' ? 'success' : 'info'">
            {{ STATUS_LABELS[row.status as ItemStatus] }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="浏览" prop="viewCount" width="80" />
      <el-table-column label="操作" width="170">
        <template #default="{ row }">
          <el-button
            size="small"
            link
            type="primary"
            :disabled="row.status === 'SOLD' || row.status === 'REMOVED'"
            @click="router.push({ name: 'item-edit', params: { id: row.id } })"
          >
            编辑
          </el-button>
          <el-button
            v-if="row.status === 'ON_SALE' || row.status === 'OFF_SHELF'"
            size="small"
            link
            @click="toggleShelf(row)"
          >
            {{ row.status === 'ON_SALE' ? '下架' : '上架' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-empty v-else description="你还没有发布过闲置商品" />

    <div v-if="total > size" class="pager-wrap">
      <el-pagination
        v-model:current-page="page"
        :page-size="size"
        :total="total"
        layout="prev, pager, next"
        @current-change="loadMyItems"
      />
    </div>
  </el-card>
</template>

<style scoped>
.header-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
}
.header-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}
.item-link {
  color: var(--campus-primary);
  text-decoration: none;
  font-weight: 500;
}
.pager-wrap {
  margin-top: 16px;
  display: flex;
  justify-content: center;
}
</style>
