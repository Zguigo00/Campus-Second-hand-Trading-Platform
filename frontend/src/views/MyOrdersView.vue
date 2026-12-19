<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  ORDER_STATUS_LABELS,
  listMyOrdersApi,
  type OrderRole,
  type OrderStatus,
  type OrderSummary
} from '@/api/orders'
import { formatDateTime } from './orderActions'

const router = useRouter()

const loading = ref(false)
const role = ref<OrderRole>('BUYER')
const statusFilter = ref<OrderStatus | ''>('')
const page = ref(1)
const size = ref(10)
const total = ref(0)
const orders = ref<OrderSummary[]>([])
let loadSeq = 0

async function loadOrders() {
  const reqSeq = ++loadSeq
  loading.value = true
  try {
    const res = await listMyOrdersApi({
      role: role.value,
      status: statusFilter.value,
      page: page.value,
      size: size.value
    })
    if (reqSeq !== loadSeq) return
    orders.value = res.records
    total.value = res.total
  } catch (err: unknown) {
    if (reqSeq !== loadSeq) return
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '加载订单列表失败')
  } finally {
    if (reqSeq === loadSeq) {
      loading.value = false
    }
  }
}

function handleRoleChange() {
  page.value = 1
  loadOrders()
}

function handleStatusChange() {
  page.value = 1
  loadOrders()
}

function statusTagType(status: OrderStatus): 'warning' | 'primary' | 'success' | 'info' {
  if (status === 'PENDING_CONFIRM') return 'warning'
  if (status === 'MEETUP_PENDING') return 'primary'
  if (status === 'COMPLETED') return 'success'
  return 'info'
}

onMounted(loadOrders)
</script>

<template>
  <el-card shadow="never">
    <template #header>
      <div class="header-row">
        <div class="title-block">
          <h2>我的订单</h2>
          <span class="subtitle">无在线支付 · 预订锁单后于校内约定地点当面验货交款</span>
        </div>
        <div class="filters">
          <el-radio-group v-model="role" size="small" @change="handleRoleChange">
            <el-radio-button value="BUYER">我买到的</el-radio-button>
            <el-radio-button value="SELLER">我卖出的</el-radio-button>
          </el-radio-group>
          <el-select
            v-model="statusFilter"
            size="small"
            placeholder="全部状态"
            clearable
            style="width: 140px"
            @change="handleStatusChange"
          >
            <el-option label="待卖家接单" value="PENDING_CONFIRM" />
            <el-option label="待线下面交" value="MEETUP_PENDING" />
            <el-option label="已完成" value="COMPLETED" />
            <el-option label="已取消" value="CANCELLED" />
          </el-select>
        </div>
      </div>
    </template>

    <div v-loading="loading">
      <el-empty v-if="!loading && orders.length === 0" description="暂无订单记录">
        <el-button type="primary" @click="router.push({ name: 'home' })">去闲置广场逛逛</el-button>
      </el-empty>

      <div v-else class="order-list">
        <el-card
          v-for="order in orders"
          :key="order.id"
          shadow="hover"
          class="order-card"
          @click="router.push({ name: 'order-detail', params: { id: order.id } })"
        >
          <div class="order-head">
            <span class="order-no">订单号：{{ order.orderNo }}</span>
            <el-tag :type="statusTagType(order.status)" size="small">
              {{ ORDER_STATUS_LABELS[order.status] }}
            </el-tag>
          </div>
          <div class="order-body">
            <div class="thumb">
              <img v-if="order.itemCoverUrl" :src="order.itemCoverUrl" :alt="order.itemTitle" />
              <div v-else class="thumb-placeholder">无图</div>
            </div>
            <div class="info">
              <div class="item-title">{{ order.itemTitle }}</div>
              <div class="meta">
                面交地点：{{ order.pickupLocation || order.pickupPointName }} ·
                {{ role === 'BUYER' ? `卖家：${order.sellerNickname}` : `买家：${order.buyerNickname}` }}
              </div>
              <div class="meta">
                下单时间：{{ formatDateTime(order.createdAt) }}
                <template v-if="order.status === 'PENDING_CONFIRM'">
                  · 接单截止：{{ formatDateTime(order.confirmExpireAt) }}
                </template>
                <template v-else-if="order.status === 'MEETUP_PENDING' && order.meetupExpireAt">
                  · 面交保护期至：{{ formatDateTime(order.meetupExpireAt) }}
                </template>
              </div>
              <el-tag v-if="order.cancelRequestedBy && order.status === 'MEETUP_PENDING'" type="danger" size="small" class="mt-4">
                有待处理的协商取消申请
              </el-tag>
            </div>
            <div class="price-col">
              <div class="total">¥{{ order.totalPrice }}</div>
              <div class="qty">¥{{ order.unitPrice }} × {{ order.quantity }}</div>
              <el-button size="small" type="primary" plain class="mt-8">查看详情</el-button>
            </div>
          </div>
        </el-card>
      </div>

      <div v-if="total > size" class="pager">
        <el-pagination
          v-model:current-page="page"
          :page-size="size"
          :total="total"
          layout="prev, pager, next, total"
          @current-change="loadOrders"
        />
      </div>
    </div>
  </el-card>
</template>

<style scoped>
.header-row {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
}
.title-block h2 {
  margin: 0;
  font-size: 18px;
}
.subtitle {
  font-size: 12px;
  color: var(--campus-muted);
}
.filters {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.order-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.order-card {
  cursor: pointer;
}
.order-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding-bottom: 10px;
  margin-bottom: 12px;
  border-bottom: 1px solid var(--campus-border);
}
.order-no {
  font-size: 13px;
  color: var(--campus-muted);
}
.order-body {
  display: flex;
  gap: 16px;
  align-items: center;
}
.thumb {
  width: 78px;
  height: 78px;
  border-radius: 8px;
  overflow: hidden;
  background: #f1f5f9;
  flex-shrink: 0;
}
.thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.thumb-placeholder {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  color: var(--campus-muted);
}
.info {
  flex: 1;
  min-width: 0;
}
.item-title {
  font-weight: 600;
  font-size: 15px;
  margin-bottom: 6px;
}
.meta {
  font-size: 12px;
  color: var(--campus-muted);
  margin-top: 3px;
}
.price-col {
  text-align: right;
  flex-shrink: 0;
}
.total {
  font-size: 18px;
  font-weight: 700;
  color: var(--campus-ink);
  font-variant-numeric: tabular-nums;
}
.qty {
  font-size: 12px;
  color: var(--campus-muted);
}
.mt-4 { margin-top: 4px; }
.mt-8 { margin-top: 8px; }
.pager {
  margin-top: 20px;
  display: flex;
  justify-content: center;
}
</style>
