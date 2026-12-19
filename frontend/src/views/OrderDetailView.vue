<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  ORDER_STATUS_LABELS,
  approveCancelOrderApi,
  cancelPendingOrderApi,
  completeOrderApi,
  confirmOrderApi,
  fetchOrderDetailApi,
  rejectCancelOrderApi,
  rejectPendingOrderApi,
  requestCancelOrderApi,
  type OrderDetail
} from '@/api/orders'
import { fetchBootstrapReference, type PickupPointItem } from '@/api/reference'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime, getAvailableOrderActions } from './orderActions'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const loading = ref(false)
const submitting = ref(false)
const order = ref<OrderDetail | null>(null)
const pickupPoints = ref<PickupPointItem[]>([])

const confirmDialogVisible = ref(false)
const confirmPickupPointId = ref<number | null>(null)
const confirmMeetupNote = ref('')

const sellerVerifyCodeInput = ref('')

const actions = computed(() =>
  order.value
    ? getAvailableOrderActions(order.value, auth.user?.id)
    : null
)

const activeStep = computed(() => {
  if (!order.value) return 0
  if (order.value.status === 'PENDING_CONFIRM') return 1
  if (order.value.status === 'MEETUP_PENDING') return 2
  if (order.value.status === 'COMPLETED') return 3
  return 1
})

let orderLoadSeq = 0

async function loadOrder() {
  const id = Number(route.params.id)
  if (!Number.isInteger(id) || id <= 0) {
    ElMessage.error('订单编号无效')
    router.replace({ name: 'orders' })
    return
  }
  const reqSeq = ++orderLoadSeq
  loading.value = true
  try {
    const [detail, refData] = await Promise.all([
      fetchOrderDetailApi(id),
      fetchBootstrapReference().catch(() => ({ colleges: [], categories: [], pickupPoints: [] }))
    ])
    if (reqSeq !== orderLoadSeq) return
    order.value = detail
    pickupPoints.value = refData.pickupPoints
  } catch (err: unknown) {
    if (reqSeq !== orderLoadSeq) return
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '无法查看该订单')
    router.replace({ name: 'orders' })
  } finally {
    if (reqSeq === orderLoadSeq) {
      loading.value = false
    }
  }
}

function openConfirmDialog() {
  if (!order.value) return
  confirmPickupPointId.value = order.value.pickupPointId
  confirmMeetupNote.value = order.value.meetupTimeNote || ''
  confirmDialogVisible.value = true
}

async function handleSellerConfirm() {
  if (!order.value) return
  submitting.value = true
  try {
    order.value = await confirmOrderApi(order.value.id, {
      pickupPointId: confirmPickupPointId.value,
      meetupTimeNote: confirmMeetupNote.value.trim() || null
    })
    confirmDialogVisible.value = false
    ElMessage.success('已确认接单，系统已生成 6 位面交核销码发送给买家')
  } catch (err: unknown) {
    showApiError(err, '接单失败')
  } finally {
    submitting.value = false
  }
}

async function handleBuyerCancelPending() {
  if (!order.value) return
  try {
    const { value } = await ElMessageBox.prompt('可选填写取消原因（不扣信用分）', '取消预订', {
      confirmButtonText: '确认取消',
      cancelButtonText: '返回',
      inputPlaceholder: '例如：临时不需要了'
    })
    submitting.value = true
    order.value = await cancelPendingOrderApi(order.value.id, value)
    ElMessage.success('订单已取消，商品库存已回补')
  } catch (err: unknown) {
    if (err !== 'cancel' && err !== 'close') {
      showApiError(err, '取消失败')
    }
  } finally {
    submitting.value = false
  }
}

async function handleSellerRejectPending() {
  if (!order.value) return
  try {
    const { value } = await ElMessageBox.prompt('可选填写拒绝原因（不扣信用分）', '拒绝接单', {
      confirmButtonText: '确认拒绝',
      cancelButtonText: '返回',
      inputPlaceholder: '例如：近期不在校无法面交'
    })
    submitting.value = true
    order.value = await rejectPendingOrderApi(order.value.id, value)
    ElMessage.success('已拒绝接单，商品库存已恢复')
  } catch (err: unknown) {
    if (err !== 'cancel' && err !== 'close') {
      showApiError(err, '拒绝接单失败')
    }
  } finally {
    submitting.value = false
  }
}

async function handleBuyerComplete() {
  if (!order.value) return
  try {
    await ElMessageBox.confirm(
      '请确认已完成线下当面验货与站外付款，确认后订单将完成且不可撤销。',
      '确认已当面收货',
      { confirmButtonText: '确认完成交易', cancelButtonText: '再等等', type: 'warning' }
    )
    submitting.value = true
    order.value = await completeOrderApi(order.value.id)
    ElMessage.success('交易已完成！')
  } catch (err: unknown) {
    if (err !== 'cancel' && err !== 'close') {
      showApiError(err, '确认收货失败')
    }
  } finally {
    submitting.value = false
  }
}

async function handleSellerCompleteWithCode() {
  if (!order.value) return
  const code = sellerVerifyCodeInput.value.trim()
  if (!/^\d{6}$/.test(code)) {
    ElMessage.warning('请输入买家出示的 6 位数字面交核销码')
    return
  }
  submitting.value = true
  try {
    order.value = await completeOrderApi(order.value.id, code)
    sellerVerifyCodeInput.value = ''
    ElMessage.success('核销成功，交易已完成！')
  } catch (err: unknown) {
    showApiError(err, '核销失败')
  } finally {
    submitting.value = false
  }
}

async function handleRequestMutualCancel() {
  if (!order.value) return
  try {
    const { value } = await ElMessageBox.prompt('请输入协商取消原因（需对方同意后释放库存）', '申请协商取消', {
      confirmButtonText: '提交申请',
      cancelButtonText: '返回',
      inputValidator: (v) => (v && v.trim().length > 0 ? true : '请填写取消原因')
    })
    submitting.value = true
    order.value = await requestCancelOrderApi(order.value.id, value.trim())
    ElMessage.success('协商取消申请已发送，等待对方确认')
  } catch (err: unknown) {
    if (err !== 'cancel' && err !== 'close') {
      showApiError(err, '提交取消申请失败')
    }
  } finally {
    submitting.value = false
  }
}

async function handleApproveMutualCancel() {
  if (!order.value) return
  try {
    await ElMessageBox.confirm(
      '同意取消后订单将立即关闭并回补商品库存，且操作不可撤销，是否确认？',
      '确认同意协商取消',
      { confirmButtonText: '同意取消', cancelButtonText: '返回', type: 'warning' }
    )
    submitting.value = true
    order.value = await approveCancelOrderApi(order.value.id)
    ElMessage.success('已同意取消，商品库存已恢复')
  } catch (err: unknown) {
    if (err !== 'cancel' && err !== 'close') {
      await showApiError(err, '操作失败')
    }
  } finally {
    submitting.value = false
  }
}

async function handleRejectMutualCancel() {
  if (!order.value) return
  submitting.value = true
  try {
    order.value = await rejectCancelOrderApi(order.value.id)
    ElMessage.info('已拒绝取消申请，订单保持待面交状态')
  } catch (err: unknown) {
    await showApiError(err, '操作失败')
  } finally {
    submitting.value = false
  }
}

async function showApiError(err: unknown, fallback: string) {
  const axiosErr = err as { response?: { status?: number; data?: { message?: string } } }
  const msg = axiosErr?.response?.data?.message
  ElMessage.error(msg || fallback)
  if (axiosErr?.response?.status === 409) {
    await loadOrder()
  }
}

watch(
  () => route.params.id,
  () => {
    sellerVerifyCodeInput.value = ''
    confirmDialogVisible.value = false
    loadOrder()
  }
)
onMounted(loadOrder)
</script>

<template>
  <div v-loading="loading">
    <el-button text class="mb-12" @click="router.push({ name: 'orders' })">← 返回我的订单</el-button>

    <el-card v-if="order && actions" shadow="never">
      <div class="top-bar">
        <div>
          <h2 class="title">订单详情</h2>
          <div class="order-no">订单号：{{ order.orderNo }}</div>
        </div>
        <el-tag
          size="large"
          :type="order.status === 'COMPLETED' ? 'success' : order.status === 'CANCELLED' ? 'info' : 'warning'"
        >
          {{ ORDER_STATUS_LABELS[order.status] }}
        </el-tag>
      </div>

      <el-steps v-if="order.status !== 'CANCELLED'" :active="activeStep" finish-status="success" align-center class="my-20">
        <el-step title="预订锁单" description="原子锁定库存" />
        <el-step title="卖家接单" description="约定面交时间地点" />
        <el-step title="校内面交" description="线下验货付款与核销" />
      </el-steps>

      <el-alert
        v-if="order.status === 'CANCELLED'"
        type="info"
        show-icon
        :closable="false"
        :title="`订单已取消（${order.cancelReason || '交易关闭'}）`"
        :description="`关闭时间：${formatDateTime(order.cancelledAt)}`"
        class="my-16"
      />

      <!-- 买家专属 6 位面交核销码展示 -->
      <div v-if="actions.isBuyer && order.status === 'MEETUP_PENDING' && order.verifyCode" class="verify-code-box">
        <div class="verify-label">您的 6 位面交核销码（仅买家可见）</div>
        <div class="verify-code">{{ order.verifyCode }}</div>
        <div class="verify-tip">请于校内自提点当面验货并站外付款后，将此核销码出示给卖家，或直接点击下方“确认已当面收货”。</div>
      </div>

      <!-- 协商取消横幅 -->
      <el-alert
        v-if="actions.canRespondToCancelRequest"
        type="warning"
        show-icon
        :closable="false"
        title="交易对方发起了协商取消申请"
        :description="`取消原因：${order.cancelReason || '无'}（申请时间：${formatDateTime(order.cancelRequestedAt)}）`"
        class="my-16"
      >
        <template #default>
          <div class="mt-8">
            <el-button size="small" type="danger" :loading="submitting" @click="handleApproveMutualCancel">
              同意取消并释放库存
            </el-button>
            <el-button size="small" :loading="submitting" @click="handleRejectMutualCancel">
              拒绝取消申请
            </el-button>
          </div>
        </template>
      </el-alert>

      <el-alert
        v-else-if="actions.waitingForCounterpartyCancelApproval"
        type="info"
        show-icon
        :closable="false"
        title="您已提交协商取消申请，正在等待交易对方确认"
        :description="`申请原因：${order.cancelReason || '无'}`"
        class="my-16"
      />

      <el-descriptions :column="2" border class="mt-16">
        <el-descriptions-item label="商品名称" :span="2">
          <router-link :to="{ name: 'item-detail', params: { id: order.itemId } }" class="item-link">
            {{ order.itemTitle }}
          </router-link>
        </el-descriptions-item>
        <el-descriptions-item label="单价 / 数量">¥{{ order.unitPrice }} × {{ order.quantity }}</el-descriptions-item>
        <el-descriptions-item label="约定面交总价">
          <strong class="price">¥{{ order.totalPrice }}</strong>（站外当面结算）
        </el-descriptions-item>
        <el-descriptions-item label="买家">
          {{ order.buyerNickname }}（信用分 {{ order.buyerCreditScore }}）
        </el-descriptions-item>
        <el-descriptions-item label="卖家">
          {{ order.sellerNickname }}（信用分 {{ order.sellerCreditScore }}）
        </el-descriptions-item>
        <el-descriptions-item label="校内自提点">{{ order.pickupPointName }}</el-descriptions-item>
        <el-descriptions-item label="约定面交时间备注">{{ order.meetupTimeNote || '双方私聊/线下面谈' }}</el-descriptions-item>
        <el-descriptions-item label="下单时间">{{ formatDateTime(order.createdAt) }}</el-descriptions-item>
        <el-descriptions-item v-if="order.status === 'PENDING_CONFIRM'" label="卖家接单截止">
          {{ formatDateTime(order.confirmExpireAt) }}
        </el-descriptions-item>
        <el-descriptions-item v-else-if="order.status === 'MEETUP_PENDING'" label="面交保护期截止">
          {{ formatDateTime(order.meetupExpireAt) }}
        </el-descriptions-item>
        <el-descriptions-item v-else-if="order.status === 'COMPLETED'" label="完成时间">
          {{ formatDateTime(order.completedAt) }}
        </el-descriptions-item>
      </el-descriptions>

      <!-- 操作区 -->
      <div class="action-panel mt-20">
        <template v-if="actions.canSellerConfirm">
          <el-button type="primary" :loading="submitting" @click="openConfirmDialog">确认接单并约定面交</el-button>
          <el-button type="danger" plain :loading="submitting" @click="handleSellerRejectPending">拒绝接单</el-button>
        </template>

        <template v-if="actions.canBuyerCancelPending">
          <el-button type="danger" plain :loading="submitting" @click="handleBuyerCancelPending">取消预订</el-button>
        </template>

        <template v-if="actions.canBuyerComplete">
          <el-button type="success" size="large" :loading="submitting" @click="handleBuyerComplete">
            确认已当面收货
          </el-button>
        </template>

        <template v-if="actions.canSellerCompleteWithCode">
          <div class="verify-input-row">
            <el-input
              v-model="sellerVerifyCodeInput"
              maxlength="6"
              placeholder="输入买家 6 位面交核销码"
              style="width: 220px"
            />
            <el-button type="success" :loading="submitting" @click="handleSellerCompleteWithCode">
              核销并完成订单
            </el-button>
          </div>
        </template>

        <template v-if="actions.canRequestMutualCancel">
          <el-button plain :loading="submitting" @click="handleRequestMutualCancel">申请协商取消</el-button>
        </template>
      </div>
    </el-card>

    <el-dialog v-model="confirmDialogVisible" title="确认接单并约定面交" width="440px">
      <el-form label-position="top">
        <el-form-item label="确认校内自提点">
          <el-select v-model="confirmPickupPointId" style="width: 100%">
            <el-option v-for="p in pickupPoints" :key="p.id" :label="p.name" :value="p.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="约定面交时间备注（选填）">
          <el-input
            v-model="confirmMeetupNote"
            maxlength="120"
            show-word-limit
            placeholder="例如：明天下午 4:30 图书馆南门台阶"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="confirmDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="handleSellerConfirm">确认接单</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.mb-12 { margin-bottom: 12px; }
.mt-8 { margin-top: 8px; }
.mt-16 { margin-top: 16px; }
.mt-20 { margin-top: 20px; }
.my-16 { margin: 16px 0; }
.my-20 { margin: 20px 0; }
.top-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.title {
  margin: 0;
  font-size: 20px;
}
.order-no {
  font-size: 13px;
  color: var(--campus-muted);
  margin-top: 4px;
}
.verify-code-box {
  background: #eff6ff;
  border: 1px dashed #3b82f6;
  border-radius: 10px;
  padding: 16px;
  text-align: center;
  margin: 16px 0;
}
.verify-label {
  font-size: 13px;
  color: #1d4ed8;
  font-weight: 600;
}
.verify-code {
  font-size: 32px;
  font-weight: 800;
  letter-spacing: 8px;
  color: #1e3a8a;
  margin: 8px 0;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
}
.verify-tip {
  font-size: 12px;
  color: #475569;
}
.item-link {
  color: var(--campus-primary);
  text-decoration: none;
  font-weight: 600;
}
.price {
  color: #dc2626;
  font-size: 16px;
}
.action-panel {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: center;
}
.verify-input-row {
  display: inline-flex;
  gap: 8px;
  align-items: center;
}
</style>
