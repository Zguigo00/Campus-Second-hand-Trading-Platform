<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  banUserApi,
  createAnnouncementApi,
  createCategoryApi,
  createCollegeApi,
  createPickupPointApi,
  deleteAnnouncementApi,
  handleAdminReportApi,
  listAdminAnnouncementsApi,
  listAdminCategoriesApi,
  listAdminCollegesApi,
  listAdminPickupPointsApi,
  listAdminReportsApi,
  listAdminUsersApi,
  listAuditLogsApi,
  toggleCategoryApi,
  toggleCollegeApi,
  togglePickupPointApi,
  unbanUserApi,
  type AdminCategory,
  type AdminCollege,
  type AdminPickupPoint,
  type AdminUserSummary,
  type AuditLogItem
} from '@/api/admin'
import type { AnnouncementItem } from '@/api/reference'
import {
  REPORT_ACTION_LABELS,
  REPORT_STATUS_LABELS,
  type ReportItem,
  type ReportResolutionAction,
  type ReportStatus
} from '@/api/reports'
import { availableResolutionActions } from './adminGuard'
import { formatDateTime } from './orderActions'

const activeTab = ref<'reports' | 'users' | 'reference' | 'audit'>('reports')

// Reports state
const loadingReports = ref(false)
const reportStatusFilter = ref<ReportStatus | ''>('PENDING')
const reportPage = ref(1)
const reportTotal = ref(0)
const reports = ref<ReportItem[]>([])
const handleDialogVisible = ref(false)
const handlingReport = ref(false)
const selectedReport = ref<ReportItem | null>(null)
const handleForm = reactive({
  action: 'DISMISS' as ReportResolutionAction,
  deductFaultCredit: true,
  resolutionNote: ''
})

// Users state
const loadingUsers = ref(false)
const userKeyword = ref('')
const userStatusFilter = ref<'ACTIVE' | 'BANNED' | ''>('')
const userPage = ref(1)
const userTotal = ref(0)
const users = ref<AdminUserSummary[]>([])

// Reference & Announcements state
const loadingRef = ref(false)
const colleges = ref<AdminCollege[]>([])
const categories = ref<AdminCategory[]>([])
const pickupPoints = ref<AdminPickupPoint[]>([])
const announcements = ref<AnnouncementItem[]>([])

const newCollege = reactive({ code: '', name: '' })
const newCategory = reactive({ code: '', name: '' })
const newPickup = reactive({ name: '', locationDesc: '' })
const newAnnouncement = reactive({ title: '', content: '', pinned: false })

// Audit logs state
const loadingLogs = ref(false)
const logPage = ref(1)
const logTotal = ref(0)
const auditLogs = ref<AuditLogItem[]>([])
const mutating = ref(false)

let reportsSeq = 0
let usersSeq = 0
let refSeq = 0
let logsSeq = 0

async function loadReports() {
  const seq = ++reportsSeq
  loadingReports.value = true
  try {
    const res = await listAdminReportsApi({
      status: reportStatusFilter.value,
      page: reportPage.value,
      size: 15
    })
    if (seq !== reportsSeq) return
    reports.value = res.records
    reportTotal.value = res.total
  } catch (err: unknown) {
    if (seq !== reportsSeq) return
    showErr(err, '加载举报列表失败')
  } finally {
    if (seq === reportsSeq) {
      loadingReports.value = false
    }
  }
}

function openHandleDialog(report: ReportItem) {
  selectedReport.value = report
  handleForm.action = 'DISMISS'
  handleForm.deductFaultCredit = true
  handleForm.resolutionNote = ''
  handleDialogVisible.value = true
}

async function submitHandleReport() {
  if (!selectedReport.value || handlingReport.value) return
  handlingReport.value = true
  try {
    const faultUserId =
      handleForm.action === 'FORCE_CANCEL_ORDER' && handleForm.deductFaultCredit
        ? selectedReport.value.targetOwnerId
        : null
    await handleAdminReportApi(selectedReport.value.id, {
      action: handleForm.action,
      faultUserId,
      resolutionNote: handleForm.resolutionNote
    })
    handleDialogVisible.value = false
    ElMessage.success('举报处置完成，已记录审计日志并通知举报人')
    await loadReports()
  } catch (err: unknown) {
    showErr(err, '处置举报失败')
    const status = (err as { response?: { status?: number } })?.response?.status
    if (status === 409) {
      handleDialogVisible.value = false
      await loadReports()
    }
  } finally {
    handlingReport.value = false
  }
}

async function loadUsers() {
  const seq = ++usersSeq
  loadingUsers.value = true
  try {
    const res = await listAdminUsersApi({
      keyword: userKeyword.value,
      status: userStatusFilter.value,
      page: userPage.value,
      size: 15
    })
    if (seq !== usersSeq) return
    users.value = res.records
    userTotal.value = res.total
  } catch (err: unknown) {
    if (seq !== usersSeq) return
    showErr(err, '加载用户列表失败')
  } finally {
    if (seq === usersSeq) {
      loadingUsers.value = false
    }
  }
}

async function handleBanUser(u: AdminUserSummary) {
  if (mutating.value) return
  try {
    const { value } = await ElMessageBox.prompt(
      `封禁用户「${u.nickname}」将立即踢下线所有会话、下架其在售商品并自动取消未完成订单回补对端库存，请输入封禁原因（最多 200 字）：`,
      '确认封禁用户',
      {
        confirmButtonText: '确认封禁',
        cancelButtonText: '取消',
        inputPlaceholder: '例如：多次面交放鸽子/发布违规信息',
        inputValidator: (v) => (!v || v.trim().length <= 200 ? true : '封禁原因不能超过 200 字')
      }
    )
    mutating.value = true
    const res = await banUserApi(u.id, value)
    ElMessage.success(`已封禁用户（级联下架 ${res.offShelvedItems} 件商品，取消 ${res.cancelledOrders} 笔订单）`)
    await loadUsers()
  } catch (err: unknown) {
    if (err !== 'cancel' && err !== 'close') {
      showErr(err, '封禁操作失败')
    }
  } finally {
    mutating.value = false
  }
}

async function handleUnbanUser(u: AdminUserSummary) {
  if (mutating.value) return
  try {
    await ElMessageBox.confirm(
      `解封「${u.nickname}」仅恢复其账号登录权限，此前已下架的商品与已取消订单不会自动恢复，是否继续？`,
      '确认解除封禁',
      { confirmButtonText: '确认解封', cancelButtonText: '取消', type: 'warning' }
    )
    mutating.value = true
    await unbanUserApi(u.id)
    ElMessage.success('已解除封禁')
    await loadUsers()
  } catch (err: unknown) {
    if (err !== 'cancel' && err !== 'close') {
      showErr(err, '解封失败')
    }
  } finally {
    mutating.value = false
  }
}

async function loadReferences() {
  const seq = ++refSeq
  loadingRef.value = true
  try {
    const [col, cat, pick, ann] = await Promise.all([
      listAdminCollegesApi(),
      listAdminCategoriesApi(),
      listAdminPickupPointsApi(),
      listAdminAnnouncementsApi()
    ])
    if (seq !== refSeq) return
    colleges.value = col
    categories.value = cat
    pickupPoints.value = pick
    announcements.value = ann
  } catch (err: unknown) {
    if (seq !== refSeq) return
    showErr(err, '加载字典与公告失败')
  } finally {
    if (seq === refSeq) {
      loadingRef.value = false
    }
  }
}

async function handleAddCollege() {
  if (mutating.value || !newCollege.code.trim() || !newCollege.name.trim()) return
  mutating.value = true
  try {
    await createCollegeApi({ code: newCollege.code.trim(), name: newCollege.name.trim() })
    newCollege.code = ''
    newCollege.name = ''
    ElMessage.success('已新增学院')
    await loadReferences()
  } catch (err: unknown) {
    showErr(err, '新增学院失败')
  } finally {
    mutating.value = false
  }
}

async function handleToggleCollege(row: AdminCollege) {
  if (mutating.value) return
  mutating.value = true
  try {
    await toggleCollegeApi(row.id, !row.enabled)
    await loadReferences()
  } catch (err: unknown) {
    showErr(err, '更新状态失败')
  } finally {
    mutating.value = false
  }
}

async function handleAddCategory() {
  if (mutating.value || !newCategory.code.trim() || !newCategory.name.trim()) return
  mutating.value = true
  try {
    await createCategoryApi({ code: newCategory.code.trim(), name: newCategory.name.trim() })
    newCategory.code = ''
    newCategory.name = ''
    ElMessage.success('已新增分类')
    await loadReferences()
  } catch (err: unknown) {
    showErr(err, '新增分类失败')
  } finally {
    mutating.value = false
  }
}

async function handleToggleCategory(row: AdminCategory) {
  if (mutating.value) return
  mutating.value = true
  try {
    await toggleCategoryApi(row.id, !row.enabled)
    await loadReferences()
  } catch (err: unknown) {
    showErr(err, '更新状态失败')
  } finally {
    mutating.value = false
  }
}

async function handleAddPickup() {
  if (mutating.value || !newPickup.name.trim()) return
  mutating.value = true
  try {
    await createPickupPointApi({
      name: newPickup.name.trim(),
      locationDesc: newPickup.locationDesc.trim() || null
    })
    newPickup.name = ''
    newPickup.locationDesc = ''
    ElMessage.success('已新增自提点')
    await loadReferences()
  } catch (err: unknown) {
    showErr(err, '新增自提点失败')
  } finally {
    mutating.value = false
  }
}

async function handleTogglePickup(row: AdminPickupPoint) {
  if (mutating.value) return
  mutating.value = true
  try {
    await togglePickupPointApi(row.id, !row.enabled)
    await loadReferences()
  } catch (err: unknown) {
    showErr(err, '更新状态失败')
  } finally {
    mutating.value = false
  }
}

async function handleCreateAnnouncement() {
  if (mutating.value) return
  if (!newAnnouncement.title.trim() || !newAnnouncement.content.trim()) {
    ElMessage.warning('请填写公告标题和内容')
    return
  }
  mutating.value = true
  try {
    await createAnnouncementApi({
      title: newAnnouncement.title.trim(),
      content: newAnnouncement.content.trim(),
      pinned: newAnnouncement.pinned,
      published: true
    })
    newAnnouncement.title = ''
    newAnnouncement.content = ''
    newAnnouncement.pinned = false
    ElMessage.success('公告已发布')
    await loadReferences()
  } catch (err: unknown) {
    showErr(err, '发布公告失败')
  } finally {
    mutating.value = false
  }
}

async function handleDeleteAnnouncement(id: number) {
  if (mutating.value) return
  try {
    await ElMessageBox.confirm('确定删除该校内公告吗？删除后将立即从首页撤下。', '确认删除公告', {
      confirmButtonText: '确认删除',
      cancelButtonText: '取消',
      type: 'warning'
    })
    mutating.value = true
    await deleteAnnouncementApi(id)
    ElMessage.success('公告已删除')
    await loadReferences()
  } catch (err: unknown) {
    if (err !== 'cancel' && err !== 'close') {
      showErr(err, '删除公告失败')
    }
  } finally {
    mutating.value = false
  }
}

async function loadAuditLogs() {
  const seq = ++logsSeq
  loadingLogs.value = true
  try {
    const res = await listAuditLogsApi(logPage.value, 20)
    if (seq !== logsSeq) return
    auditLogs.value = res.records
    logTotal.value = res.total
  } catch (err: unknown) {
    if (seq !== logsSeq) return
    showErr(err, '加载审计日志失败')
  } finally {
    if (seq === logsSeq) {
      loadingLogs.value = false
    }
  }
}

function handleTabChange(name: string | number) {
  if (name === 'reports') void loadReports()
  else if (name === 'users') void loadUsers()
  else if (name === 'reference') void loadReferences()
  else if (name === 'audit') void loadAuditLogs()
}

function showErr(err: unknown, fallback: string) {
  const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
  ElMessage.error(msg || fallback)
}

onMounted(loadReports)
</script>

<template>
  <el-card shadow="never">
    <div class="console-header">
      <div>
        <h2 class="title">学院二手平台治理后台</h2>
        <span class="subtitle">所有管理员写操作均通过 Spring AOP 自动落库审计日志</span>
      </div>
    </div>

    <el-tabs v-model="activeTab" @tab-change="handleTabChange">
      <!-- 1. 举报审核 -->
      <el-tab-pane label="举报审核与凭证" name="reports">
        <div class="toolbar">
          <el-radio-group
            v-model="reportStatusFilter"
            size="small"
            @change="() => { reportPage = 1; loadReports() }"
          >
            <el-radio-button value="PENDING">待审核</el-radio-button>
            <el-radio-button value="RESOLVED">已处理</el-radio-button>
            <el-radio-button value="DISMISSED">已忽略</el-radio-button>
            <el-radio-button value="">全部</el-radio-button>
          </el-radio-group>
          <el-button size="small" plain @click="loadReports">刷新短效凭证链接</el-button>
        </div>

        <el-table :data="reports" v-loading="loadingReports" border size="small">
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column label="类型 / 目标" min-width="180">
            <template #default="{ row }">
              <el-tag size="small" :type="row.targetType === 'ORDER' ? 'warning' : 'primary'">
                {{ row.targetType === 'ORDER' ? '订单纠纷' : '商品举报' }}
              </el-tag>
              <div class="mt-4">{{ row.targetSummary }}</div>
            </template>
          </el-table-column>
          <el-table-column label="举报人 / 原因" min-width="180">
            <template #default="{ row }">
              <div><strong>{{ row.reporterNickname }}</strong>：{{ row.reason }}</div>
              <div v-if="row.detail" class="muted">{{ row.detail }}</div>
            </template>
          </el-table-column>
          <el-table-column label="私有 R2 凭证（5分钟有效）" width="180">
            <template #default="{ row }">
              <div v-if="row.evidenceUrls.length > 0" class="ev-grid">
                <el-image
                  v-for="(url, i) in row.evidenceUrls"
                  :key="i"
                  :src="url"
                  :preview-src-list="row.evidenceUrls"
                  :initial-index="i"
                  preview-teleported
                  fit="cover"
                  class="ev-img"
                />
              </div>
              <span v-else class="muted">无截图</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag size="small" :type="row.status === 'PENDING' ? 'danger' : row.status === 'RESOLVED' ? 'success' : 'info'">
                {{ REPORT_STATUS_LABELS[row.status as ReportStatus] }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="时间" width="145">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="110" fixed="right">
            <template #default="{ row }">
              <el-button v-if="row.status === 'PENDING'" size="small" type="primary" @click="openHandleDialog(row)">
                审核处置
              </el-button>
              <span v-else class="muted">{{ row.resolutionNote || '已结案' }}</span>
            </template>
          </el-table-column>
        </el-table>

        <div v-if="reportTotal > 15" class="pager">
          <el-pagination
            v-model:current-page="reportPage"
            :page-size="15"
            :total="reportTotal"
            layout="prev, pager, next"
            @current-change="loadReports"
          />
        </div>
      </el-tab-pane>

      <!-- 2. 用户封禁治理 -->
      <el-tab-pane label="用户封禁治理" name="users">
        <div class="toolbar">
          <el-input
            v-model="userKeyword"
            size="small"
            placeholder="搜索学号 / 昵称 / 邮箱"
            clearable
            style="width: 240px"
            @keyup.enter="() => { userPage = 1; loadUsers() }"
          />
          <el-select
            v-model="userStatusFilter"
            size="small"
            placeholder="状态筛选"
            clearable
            style="width: 130px"
            @change="() => { userPage = 1; loadUsers() }"
          >
            <el-option label="正常" value="ACTIVE" />
            <el-option label="已封禁" value="BANNED" />
          </el-select>
          <el-button size="small" type="primary" @click="() => { userPage = 1; loadUsers() }">查询</el-button>
        </div>

        <el-table :data="users" v-loading="loadingUsers" border size="small">
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="studentNo" label="学号" width="120" />
          <el-table-column prop="nickname" label="昵称" width="130" />
          <el-table-column prop="email" label="邮箱" min-width="180" />
          <el-table-column label="信用分 / 评价" width="130">
            <template #default="{ row }">
              <strong>{{ row.creditScore }}</strong>（{{ row.positiveReviews }}/{{ row.totalReviews }}）
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag size="small" :type="row.status === 'ACTIVE' ? 'success' : 'danger'">
                {{ row.status === 'ACTIVE' ? '正常' : '已封禁' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="120" fixed="right">
            <template #default="{ row }">
              <template v-if="row.role !== 'ADMIN'">
                <el-button v-if="row.status === 'ACTIVE'" size="small" type="danger" plain @click="handleBanUser(row)">
                  封禁
                </el-button>
                <el-button v-else size="small" type="success" plain @click="handleUnbanUser(row)">
                  解封
                </el-button>
              </template>
              <el-tag v-else size="small" effect="plain">管理员</el-tag>
            </template>
          </el-table-column>
        </el-table>

        <div v-if="userTotal > 15" class="pager">
          <el-pagination
            v-model:current-page="userPage"
            :page-size="15"
            :total="userTotal"
            layout="prev, pager, next"
            @current-change="loadUsers"
          />
        </div>
      </el-tab-pane>

      <!-- 3. 公告与校内基础字典 -->
      <el-tab-pane label="公告与基础字典" name="reference">
        <div v-loading="loadingRef" class="ref-sections">
          <section class="ref-box">
            <h4>校内公告发布</h4>
            <div class="inline-form">
              <el-input v-model="newAnnouncement.title" placeholder="公告标题（如：期末面交防骗提醒）" style="max-width: 280px" />
              <el-input v-model="newAnnouncement.content" placeholder="公告正文内容" style="flex: 1" />
              <el-checkbox v-model="newAnnouncement.pinned">置顶</el-checkbox>
              <el-button type="primary" @click="handleCreateAnnouncement">发布公告</el-button>
            </div>
            <el-table :data="announcements" border size="small" class="mt-8">
              <el-table-column prop="title" label="标题" width="220" />
              <el-table-column prop="content" label="内容" />
              <el-table-column label="置顶" width="70">
                <template #default="{ row }">{{ row.pinned ? '是' : '否' }}</template>
              </el-table-column>
              <el-table-column label="操作" width="80">
                <template #default="{ row }">
                  <el-button size="small" type="danger" text @click="handleDeleteAnnouncement(row.id)">删除</el-button>
                </template>
              </el-table-column>
            </el-table>
          </section>

          <el-row :gutter="16">
            <el-col :xs="24" :md="8">
              <section class="ref-box">
                <h4>学院列表</h4>
                <div class="inline-form">
                  <el-input v-model="newCollege.code" size="small" placeholder="编码" style="width: 85px" />
                  <el-input v-model="newCollege.name" size="small" placeholder="学院名" />
                  <el-button size="small" type="primary" @click="handleAddCollege">添加</el-button>
                </div>
                <div v-for="c in colleges" :key="c.id" class="dict-row">
                  <span>{{ c.name }} <small class="muted">({{ c.code }})</small></span>
                  <el-switch :model-value="c.enabled" size="small" @change="handleToggleCollege(c)" />
                </div>
              </section>
            </el-col>

            <el-col :xs="24" :md="8">
              <section class="ref-box">
                <h4>商品分类</h4>
                <div class="inline-form">
                  <el-input v-model="newCategory.code" size="small" placeholder="编码" style="width: 85px" />
                  <el-input v-model="newCategory.name" size="small" placeholder="分类名" />
                  <el-button size="small" type="primary" @click="handleAddCategory">添加</el-button>
                </div>
                <div v-for="c in categories" :key="c.id" class="dict-row">
                  <span>{{ c.name }} <small class="muted">({{ c.code }})</small></span>
                  <el-switch :model-value="c.enabled" size="small" @change="handleToggleCategory(c)" />
                </div>
              </section>
            </el-col>

            <el-col :xs="24" :md="8">
              <section class="ref-box">
                <h4>校内自提点</h4>
                <div class="inline-form">
                  <el-input v-model="newPickup.name" size="small" placeholder="自提点名称" />
                  <el-button size="small" type="primary" @click="handleAddPickup">添加</el-button>
                </div>
                <div v-for="p in pickupPoints" :key="p.id" class="dict-row">
                  <span>{{ p.name }}</span>
                  <el-switch :model-value="p.enabled" size="small" @change="handleTogglePickup(p)" />
                </div>
              </section>
            </el-col>
          </el-row>
        </div>
      </el-tab-pane>

      <!-- 4. AOP 审计日志 -->
      <el-tab-pane label="管理员审计日志" name="audit">
        <el-table :data="auditLogs" v-loading="loadingLogs" border size="small">
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="operatorNickname" label="操作管理员" width="120" />
          <el-table-column prop="action" label="动作" width="170" />
          <el-table-column label="目标" width="140">
            <template #default="{ row }">{{ row.targetType }} #{{ row.targetId }}</template>
          </el-table-column>
          <el-table-column prop="summary" label="摘要" min-width="200" />
          <el-table-column prop="clientIp" label="来源 IP" width="130" />
          <el-table-column label="操作时间" width="150">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
        </el-table>

        <div v-if="logTotal > 20" class="pager">
          <el-pagination
            v-model:current-page="logPage"
            :page-size="20"
            :total="logTotal"
            layout="prev, pager, next"
            @current-change="loadAuditLogs"
          />
        </div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog
      v-model="handleDialogVisible"
      title="审阅并处置举报"
      width="480px"
      :show-close="!handlingReport"
      :close-on-click-modal="!handlingReport"
      :close-on-press-escape="!handlingReport"
    >
      <div v-if="selectedReport">
        <p><strong>举报目标：</strong>{{ selectedReport.targetSummary }}</p>
        <p><strong>举报原因：</strong>{{ selectedReport.reason }}</p>
        <el-form label-position="top" class="mt-8">
          <el-form-item label="处置方式">
            <el-select v-model="handleForm.action" style="width: 100%">
              <el-option
                v-for="act in availableResolutionActions(selectedReport.targetType)"
                :key="act"
                :label="REPORT_ACTION_LABELS[act]"
                :value="act"
              />
            </el-select>
          </el-form-item>
          <el-form-item v-if="handleForm.action === 'FORCE_CANCEL_ORDER' && selectedReport.targetOwnerId">
            <el-checkbox v-model="handleForm.deductFaultCredit">
              判定被举报方（用户 #{{ selectedReport.targetOwnerId }}）面交违约，扣除 3 分信用
            </el-checkbox>
          </el-form-item>
          <el-form-item label="处置说明（将通知举报人）">
            <el-input
              v-model="handleForm.resolutionNote"
              type="textarea"
              :rows="3"
              maxlength="500"
              show-word-limit
              placeholder="填写核实依据与裁决说明..."
            />
          </el-form-item>
        </el-form>
      </div>
      <template #footer>
        <el-button :disabled="handlingReport" @click="handleDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="handlingReport" @click="submitHandleReport">确认执行</el-button>
      </template>
    </el-dialog>
  </el-card>
</template>

<style scoped>
.console-header {
  margin-bottom: 12px;
}
.title {
  margin: 0;
  font-size: 20px;
}
.subtitle {
  font-size: 12px;
  color: var(--campus-muted);
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}
.mt-4 { margin-top: 4px; }
.mt-8 { margin-top: 8px; }
.muted {
  color: var(--campus-muted);
  font-size: 12px;
}
.ev-grid {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}
.ev-img {
  width: 44px;
  height: 44px;
  border-radius: 4px;
  cursor: pointer;
}
.pager {
  margin-top: 14px;
  display: flex;
  justify-content: center;
}
.ref-sections {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.ref-box {
  border: 1px solid var(--campus-border);
  border-radius: 8px;
  padding: 12px;
}
.ref-box h4 {
  margin: 0 0 10px;
  font-size: 14px;
}
.inline-form {
  display: flex;
  gap: 8px;
  align-items: center;
  flex-wrap: wrap;
}
.dict-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 6px 0;
  border-bottom: 1px solid #f1f5f9;
  font-size: 13px;
}
</style>
