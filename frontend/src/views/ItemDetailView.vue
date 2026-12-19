<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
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
import { openChatSessionApi } from '@/api/chat'
import {
  createItemCommentApi,
  deleteItemCommentApi,
  listItemCommentsApi,
  type ItemComment
} from '@/api/comments'
import { createOrderApi, issueIdempotencyTokenApi } from '@/api/orders'
import { fetchBootstrapReference, type BootstrapReference } from '@/api/reference'
import ReportDialog from '@/components/ReportDialog.vue'
import { useAuthStore } from '@/stores/auth'
import {
  formatDateTime,
  shouldRefreshIdempotencyTokenAfterOrderError,
  shouldShowQuantityStepper
} from './orderActions'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const loading = ref(false)
const item = ref<ItemDetail | null>(null)
const activeImage = ref('')
const reference = ref<BootstrapReference>({ colleges: [], categories: [], pickupPoints: [] })

const orderDialogVisible = ref(false)
const preparingOrder = ref(false)
const submittingOrder = ref(false)
const idempotencyKey = ref('')
const orderQuantity = ref(1)
const orderPickupPointId = ref<number | null>(null)
const orderMeetupNote = ref('')

const openingChat = ref(false)
const reportDialogVisible = ref(false)
const loadingComments = ref(false)
const submittingComment = ref(false)
const comments = ref<ItemComment[]>([])
const commentPage = ref(1)
const commentSize = 10
const commentTotal = ref(0)
const commentDraft = ref('')
const replyTarget = ref<ItemComment | null>(null)

const isOwner = computed(() => Boolean(auth.user && item.value && auth.user.id === item.value.sellerId))
const canBook = computed(() => Boolean(item.value && item.value.status === 'ON_SALE' && item.value.stock > 0))
const canComment = computed(() =>
  Boolean(item.value && (item.value.status === 'ON_SALE' || item.value.status === 'LOCKED'))
)
const showQuantityStepper = computed(() => shouldShowQuantityStepper(item.value?.stock ?? 0))

const collegeName = computed(() =>
  item.value?.collegeId
    ? reference.value.colleges.find((c) => c.id === item.value?.collegeId)?.name || ''
    : ''
)
const categoryName = computed(
  () => reference.value.categories.find((c) => c.id === item.value?.categoryId)?.name || '分类'
)
const pickupName = computed(() =>
  item.value?.pickupPointId
    ? reference.value.pickupPoints.find((p) => p.id === item.value?.pickupPointId)?.name || '校内自提点'
    : '私聊约定地点'
)

let detailLoadSeq = 0
let bookingDialogSeq = 0
let commentLoadSeq = 0

async function loadDetail() {
  const id = Number(route.params.id)
  if (!Number.isInteger(id) || id <= 0) {
    ElMessage.error('商品编号无效')
    router.replace({ name: 'home' })
    return
  }
  const reqSeq = ++detailLoadSeq
  loading.value = true
  try {
    const [detail, refData] = await Promise.all([
      fetchItemDetailApi(id),
      fetchBootstrapReference().catch(() => ({ colleges: [], categories: [], pickupPoints: [] }))
    ])
    if (reqSeq !== detailLoadSeq) return
    item.value = detail
    reference.value = refData
    activeImage.value = detail.imageUrls[0] || ''
    void loadComments(detail.id)
  } catch (err: unknown) {
    if (reqSeq !== detailLoadSeq) return
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '商品不存在或已下架')
    router.replace({ name: 'home' })
  } finally {
    if (reqSeq === detailLoadSeq) {
      loading.value = false
    }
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

async function openBookingDialog() {
  if (!item.value) return
  if (!auth.isAuthenticated) {
    router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }
  const seq = ++bookingDialogSeq
  orderQuantity.value = 1
  orderPickupPointId.value = item.value.pickupPointId
  orderMeetupNote.value = ''
  idempotencyKey.value = ''
  orderDialogVisible.value = true
  preparingOrder.value = true
  try {
    const res = await issueIdempotencyTokenApi()
    if (seq !== bookingDialogSeq || !orderDialogVisible.value) return
    idempotencyKey.value = res.token
  } catch (err: unknown) {
    if (seq !== bookingDialogSeq) return
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '获取防重提交令牌失败，请稍后重试')
    orderDialogVisible.value = false
  } finally {
    if (seq === bookingDialogSeq) {
      preparingOrder.value = false
    }
  }
}

function handleBookingDialogClosed() {
  bookingDialogSeq++
  idempotencyKey.value = ''
  preparingOrder.value = false
}

async function handleSubmitOrder() {
  if (!item.value || !idempotencyKey.value || submittingOrder.value) return
  const safeQuantity = Math.max(1, Math.min(item.value.stock, 99, Number(orderQuantity.value) || 1))
  submittingOrder.value = true
  try {
    const created = await createOrderApi(
      {
        itemId: item.value.id,
        quantity: safeQuantity,
        pickupPointId: typeof orderPickupPointId.value === 'number' ? orderPickupPointId.value : null,
        meetupTimeNote: orderMeetupNote.value.trim() || null
      },
      idempotencyKey.value
    )
    orderDialogVisible.value = false
    ElMessage.success('预订锁单成功！等待卖家确认面交')
    router.push({ name: 'order-detail', params: { id: created.id } })
  } catch (err: unknown) {
    const axiosErr = err as { response?: { status?: number; data?: { code?: number; message?: string } } }
    const httpStatus = axiosErr?.response?.status
    const apiCode = axiosErr?.response?.data?.code
    const strategy = shouldRefreshIdempotencyTokenAfterOrderError(httpStatus, apiCode)

    if (strategy === 'UNKNOWN_OUTCOME') {
      orderDialogVisible.value = false
      ElMessage.warning('网络响应超时，订单可能已提交成功，请先前往「我的订单」核实，避免重复预订')
      return
    }

    const msg = axiosErr?.response?.data?.message
    ElMessage.error(msg || '预订失败，商品可能已被抢先预订')
    await loadDetail()

    if (!item.value || item.value.status !== 'ON_SALE' || item.value.stock <= 0) {
      orderDialogVisible.value = false
      return
    }
    orderQuantity.value = Math.min(safeQuantity, item.value.stock)

    if (strategy === 'REFRESH' && orderDialogVisible.value) {
      const seq = ++bookingDialogSeq
      idempotencyKey.value = ''
      try {
        const refreshed = await issueIdempotencyTokenApi()
        if (seq === bookingDialogSeq && orderDialogVisible.value) {
          idempotencyKey.value = refreshed.token
        }
      } catch {
        orderDialogVisible.value = false
      }
    }
  } finally {
    submittingOrder.value = false
  }
}

async function loadComments(itemId: number) {
  const seq = ++commentLoadSeq
  loadingComments.value = true
  try {
    const res = await listItemCommentsApi(itemId, commentPage.value, commentSize)
    if (seq !== commentLoadSeq) return
    comments.value = res.records
    commentTotal.value = res.total
  } catch {
    if (seq !== commentLoadSeq) return
    comments.value = []
    commentTotal.value = 0
  } finally {
    if (seq === commentLoadSeq) {
      loadingComments.value = false
    }
  }
}

async function handleContactSeller() {
  if (!item.value || openingChat.value) return
  if (!auth.isAuthenticated) {
    router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }
  openingChat.value = true
  try {
    const session = await openChatSessionApi(item.value.id)
    router.push({ name: 'chat', query: { sessionId: String(session.id) } })
  } catch (err: unknown) {
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '发起私聊失败')
  } finally {
    openingChat.value = false
  }
}

async function handleSubmitComment() {
  if (!item.value || submittingComment.value || !canComment.value) return
  if (!auth.isAuthenticated) {
    router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }
  const content = commentDraft.value.trim()
  if (!content) {
    ElMessage.warning('请输入留言内容')
    return
  }
  const targetItemId = item.value.id
  const targetParentId = replyTarget.value?.id ?? null
  submittingComment.value = true
  try {
    await createItemCommentApi(targetItemId, {
      parentId: targetParentId,
      content
    })
    if (item.value?.id !== targetItemId) return
    commentDraft.value = ''
    replyTarget.value = null
    ElMessage.success('留言发布成功')
    commentPage.value = 1
    await loadComments(targetItemId)
  } catch (err: unknown) {
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '留言发送失败')
  } finally {
    submittingComment.value = false
  }
}

async function handleDeleteComment(commentId: number) {
  if (!item.value) return
  const targetItemId = item.value.id
  try {
    await deleteItemCommentApi(commentId)
    if (item.value?.id !== targetItemId) return
    ElMessage.success('留言已删除')
    await loadComments(targetItemId)
  } catch (err: unknown) {
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '删除留言失败')
  }
}

function canDeleteComment(c: ItemComment): boolean {
  if (!auth.user) return false
  return auth.user.id === c.userId || auth.isAdmin
}

function handleOpenReportItem() {
  if (!auth.isAuthenticated) {
    router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }
  reportDialogVisible.value = true
}

watch(
  () => route.params.id,
  () => {
    orderDialogVisible.value = false
    reportDialogVisible.value = false
    commentLoadSeq++
    comments.value = []
    commentTotal.value = 0
    commentPage.value = 1
    replyTarget.value = null
    commentDraft.value = ''
    loadDetail()
  }
)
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
            <div v-else class="no-img-placeholder">暂无商品图片</div>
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
            <el-descriptions-item :label="collegeName ? '分类 / 学院' : '分类'">
              {{ collegeName ? `${categoryName} · ${collegeName}` : categoryName }}
            </el-descriptions-item>
            <el-descriptions-item label="面交地点">{{ pickupName }}</el-descriptions-item>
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
              <el-button
                type="primary"
                size="large"
                :disabled="!canBook"
                @click="openBookingDialog"
              >
                {{ canBook ? '立即预订锁单（校内面交）' : '暂不可预订' }}
              </el-button>
              <el-button
                size="large"
                plain
                :loading="openingChat"
                @click="handleContactSeller"
              >
                联系卖家私聊
              </el-button>
              <el-button size="large" type="danger" text @click="handleOpenReportItem">
                举报商品
              </el-button>
            </template>
          </div>
        </el-col>
      </el-row>

      <el-divider />
      <h3>商品详情描述</h3>
      <p class="desc-text" :class="{ 'desc-empty': !item.description }">
        {{ item.description || '卖家未填写详细描述，可私聊或留言咨询' }}
      </p>
    </el-card>

    <el-card v-if="item" shadow="never" class="mt-16">
      <div class="comment-header">
        <h3 class="comment-heading">公开问答留言（{{ commentTotal }}）</h3>
        <span class="muted">支持一级提问与二级回复，所有同学可见</span>
      </div>

      <div v-if="canComment" class="comment-editor">
        <div v-if="replyTarget" class="reply-banner">
          <span>正在回复 <strong>{{ replyTarget.userNickname }}</strong>：{{ replyTarget.content.slice(0, 40) }}</span>
          <el-button text size="small" @click="replyTarget = null">取消回复</el-button>
        </div>
        <div class="comment-input-row">
          <el-input
            v-model="commentDraft"
            type="textarea"
            :rows="2"
            maxlength="500"
            show-word-limit
            :placeholder="auth.isAuthenticated ? '咨询商品成色、购买渠道或约定面交地点...' : '登录后即可公开留言咨询卖家'"
          />
          <el-button type="primary" :loading="submittingComment" @click="handleSubmitComment">
            {{ replyTarget ? '发布回复' : '发布留言' }}
          </el-button>
        </div>
      </div>
      <el-alert v-else type="info" :closable="false" title="当前商品已下架或售出，暂不可新增留言" class="mb-12" />

      <div v-loading="loadingComments" class="comment-list">
        <el-empty v-if="!loadingComments && comments.length === 0" description="暂无公开留言，来提第一个问题吧" :image-size="60" />

        <div v-for="c in comments" :key="c.id" class="comment-item">
          <div class="comment-meta">
            <strong>{{ c.userNickname }}</strong>
            <el-tag v-if="c.isSeller" size="small" type="success" effect="plain">卖家</el-tag>
            <span class="comment-time">{{ formatDateTime(c.createdAt) }}</span>
            <div class="comment-ops">
              <el-button v-if="auth.isAuthenticated && canComment" text size="small" @click="replyTarget = c">回复</el-button>
              <el-button v-if="canDeleteComment(c)" text type="danger" size="small" @click="handleDeleteComment(c.id)">删除</el-button>
            </div>
          </div>
          <p class="comment-body">{{ c.content }}</p>

          <div v-if="c.replies.length > 0" class="reply-list">
            <div v-for="r in c.replies" :key="r.id" class="reply-item">
              <div class="comment-meta">
                <strong>{{ r.userNickname }}</strong>
                <el-tag v-if="r.isSeller" size="small" type="success" effect="plain">卖家</el-tag>
                <span v-if="r.replyToNickname" class="muted">回复 {{ r.replyToNickname }}</span>
                <span class="comment-time">{{ formatDateTime(r.createdAt) }}</span>
                <div class="comment-ops">
                  <el-button v-if="auth.isAuthenticated && canComment" text size="small" @click="replyTarget = r">回复</el-button>
                  <el-button v-if="canDeleteComment(r)" text type="danger" size="small" @click="handleDeleteComment(r.id)">删除</el-button>
                </div>
              </div>
              <p class="comment-body">{{ r.content }}</p>
            </div>
          </div>
        </div>
      </div>

      <div v-if="commentTotal > commentSize" class="comment-pager">
        <el-pagination
          v-model:current-page="commentPage"
          :page-size="commentSize"
          :total="commentTotal"
          layout="prev, pager, next"
          @current-change="item && loadComments(item.id)"
        />
      </div>
    </el-card>

    <el-dialog
      v-model="orderDialogVisible"
      title="确认预订锁单（无在线支付）"
      width="460px"
      :close-on-click-modal="!submittingOrder"
      @closed="handleBookingDialogClosed"
    >
      <div v-if="item" v-loading="preparingOrder">
        <el-alert
          type="info"
          :closable="false"
          show-icon
          title="本平台不提供在线支付：锁单成功后请在 24 小时内等待卖家接单，并于校内自提点当面验货付款。"
          class="mb-12"
        />
        <el-form label-position="top">
          <el-form-item label="商品">
            <strong>{{ item.title }}</strong>（单价 ¥{{ item.price }}）
          </el-form-item>
          <el-form-item v-if="showQuantityStepper" label="预订数量">
            <el-input-number v-model="orderQuantity" :min="1" :max="Math.min(item.stock, 99)" />
          </el-form-item>
          <el-form-item label="约定校内自提点（选填）">
            <el-select v-model="orderPickupPointId" clearable placeholder="不选则私聊约定面交地点" style="width: 100%">
              <el-option v-for="p in reference.pickupPoints" :key="p.id" :label="p.name" :value="p.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="期望面交时间备注（选填）">
            <el-input
              v-model="orderMeetupNote"
              maxlength="120"
              show-word-limit
              placeholder="例如：今天下午下课后 5 点图书馆南门"
            />
          </el-form-item>
        </el-form>
      </div>
      <template #footer>
        <el-button :disabled="submittingOrder" @click="orderDialogVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="submittingOrder"
          :disabled="preparingOrder || !idempotencyKey"
          @click="handleSubmitOrder"
        >
          确认锁单（¥{{ item ? (Number(item.price) * (Number(orderQuantity) || 0)).toFixed(2) : '0.00' }}）
        </el-button>
      </template>
    </el-dialog>

    <ReportDialog
      v-if="item"
      v-model="reportDialogVisible"
      target-type="ITEM"
      :target-id="item.id"
      :target-title="item.title"
    />
  </div>
</template>

<style scoped>
.mb-12 { margin-bottom: 12px; }
.mt-16 { margin-top: 16px; }
.main-img {
  aspect-ratio: 4 / 3;
  background: var(--campus-subtle);
  border-radius: var(--campus-radius-md);
  overflow: hidden;
}
.main-img img {
  width: 100%;
  height: 100%;
  object-fit: contain;
}
.no-img-placeholder {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--campus-muted);
  font-size: 14px;
}
.thumbs {
  margin-top: 10px;
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.thumbs img {
  width: 60px;
  height: 60px;
  object-fit: cover;
  border-radius: 10px;
  cursor: pointer;
  border: 2px solid transparent;
  opacity: 0.72;
  transition: opacity 0.15s ease, border-color 0.15s ease;
}
.thumbs img:hover,
.thumbs img.active {
  opacity: 1;
  border-color: var(--campus-primary);
}
.status-line {
  display: flex;
  align-items: center;
  gap: 8px;
}
.views {
  margin-left: auto;
  font-size: 12px;
  color: var(--campus-muted);
}
.detail-title {
  margin: 14px 0 12px;
  font-size: 22px;
  font-weight: 700;
  letter-spacing: -0.02em;
  line-height: 1.35;
}
.price-box {
  display: flex;
  align-items: baseline;
  gap: 12px;
  background: var(--campus-subtle);
  padding: 14px 18px;
  border-radius: var(--campus-radius-md);
  font-variant-numeric: tabular-nums;
}
.price {
  color: var(--campus-ink);
  font-size: 28px;
  font-weight: 700;
  letter-spacing: -0.025em;
}
.orig-price {
  color: #a1a1aa;
  text-decoration: line-through;
  font-size: 14px;
}
.meetup-note {
  margin-left: auto;
  font-size: 12px;
  color: var(--campus-muted);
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
.desc-empty {
  color: var(--campus-muted);
}
.comment-header {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 12px;
}
.comment-heading {
  margin: 0;
  font-size: 16px;
}
.comment-editor {
  margin-bottom: 16px;
}
.reply-banner {
  display: flex;
  justify-content: space-between;
  align-items: center;
  background: #f1f5f9;
  padding: 6px 12px;
  border-radius: 6px;
  margin-bottom: 8px;
  font-size: 13px;
}
.comment-input-row {
  display: flex;
  gap: 10px;
  align-items: flex-end;
}
.comment-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.comment-item {
  border-bottom: 1px solid #f1f5f9;
  padding-bottom: 12px;
}
.comment-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}
.comment-time {
  color: var(--campus-muted);
  font-size: 12px;
}
.comment-ops {
  margin-left: auto;
  display: flex;
  gap: 4px;
}
.comment-body {
  margin: 6px 0 0;
  font-size: 14px;
  line-height: 1.6;
  white-space: pre-wrap;
}
.reply-list {
  margin-top: 10px;
  margin-left: 20px;
  padding-left: 12px;
  border-left: 2px solid #e2e8f0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.comment-pager {
  margin-top: 16px;
  display: flex;
  justify-content: center;
}
</style>
