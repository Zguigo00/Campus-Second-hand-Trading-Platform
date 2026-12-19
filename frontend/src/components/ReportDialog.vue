<script setup lang="ts">
import { onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { uploadFileDirectly } from '@/api/media'
import { submitReportApi, type ReportTargetType } from '@/api/reports'
import TurnstileWidget from '@/components/TurnstileWidget.vue'
import { isTurnstileConfigured } from '@/components/turnstile'

const props = defineProps<{
  modelValue: boolean
  targetType: ReportTargetType
  targetId: number
  targetTitle: string
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', visible: boolean): void
  (e: 'submitted'): void
}>()

interface UploadedEvidence {
  key: string
  previewUrl: string
}

const ITEM_REASONS = ['疑似违禁品/违规信息', '描述严重不符/盗图', '诱导站外诈骗/恶意引流', '垃圾广告/刷屏', '其他违规']
const ORDER_REASONS = ['约定面交放鸽子/爽约', '实物与描述严重不符', '言语辱骂/骚扰', '恶意拒绝协商取消', '其他交易纠纷']

const turnstileEnabled = isTurnstileConfigured(import.meta.env.VITE_TURNSTILE_SITE_KEY)
const turnstileRef = ref<InstanceType<typeof TurnstileWidget> | null>(null)
const uploading = ref(false)
const submitting = ref(false)
const evidences = ref<UploadedEvidence[]>([])
let uploadSessionSeq = 0

const form = reactive({
  reason: '',
  detail: '',
  turnstileToken: ''
})

function revokeAllPreviews() {
  for (const item of evidences.value) {
    URL.revokeObjectURL(item.previewUrl)
  }
  evidences.value = []
}

function resetForm() {
  uploadSessionSeq++
  uploading.value = false
  form.reason = ''
  form.detail = ''
  form.turnstileToken = ''
  revokeAllPreviews()
  turnstileRef.value?.reset()
}

watch(
  () => props.modelValue,
  (visible) => {
    if (!visible) {
      resetForm()
    }
  }
)

onBeforeUnmount(() => {
  uploadSessionSeq++
  revokeAllPreviews()
})

async function handleFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files || [])
  input.value = ''
  if (!files.length || uploading.value || submitting.value) return
  if (evidences.value.length + files.length > 4) {
    ElMessage.warning('最多上传 4 张举报凭证截图')
    return
  }
  const seq = uploadSessionSeq
  uploading.value = true
  try {
    for (const file of files) {
      const uploaded = await uploadFileDirectly(file, 'PRIVATE_EVIDENCE')
      if (seq !== uploadSessionSeq) {
        return
      }
      evidences.value.push({
        key: uploaded.objectKey,
        previewUrl: URL.createObjectURL(file)
      })
    }
    if (seq === uploadSessionSeq) {
      ElMessage.success('凭证已加密上传至私有存储桶')
    }
  } catch (err: unknown) {
    if (seq !== uploadSessionSeq) return
    const axiosErr = err as { response?: { data?: { message?: string } }; message?: string }
    ElMessage.error(axiosErr?.response?.data?.message || axiosErr?.message || '凭证上传失败')
  } finally {
    if (seq === uploadSessionSeq) {
      uploading.value = false
    }
  }
}

function removeEvidence(idx: number) {
  const removed = evidences.value.splice(idx, 1)[0]
  if (removed) {
    URL.revokeObjectURL(removed.previewUrl)
  }
}

async function handleSubmit() {
  if (submitting.value || uploading.value) return
  const reason = form.reason.trim()
  if (!reason || reason.length > 64) {
    ElMessage.warning('请选择或填写 1 至 64 字以内的举报原因')
    return
  }
  if (turnstileEnabled && !form.turnstileToken) {
    ElMessage.warning('请先完成人机安全验证')
    return
  }
  submitting.value = true
  try {
    await submitReportApi({
      targetType: props.targetType,
      targetId: props.targetId,
      reason,
      detail: form.detail.trim() || null,
      evidenceKeys: evidences.value.map((e) => e.key),
      turnstileToken: form.turnstileToken || undefined
    })
    ElMessage.success('举报已提交，管理员将在后台审核处理并向您推送结果')
    emit('submitted')
    emit('update:modelValue', false)
  } catch (err: unknown) {
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '举报提交失败')
    turnstileRef.value?.reset()
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="targetType === 'ITEM' ? '举报违规商品' : '发起订单纠纷申诉/举报'"
    width="500px"
    :show-close="!(submitting || uploading)"
    :close-on-click-modal="!(submitting || uploading)"
    :close-on-press-escape="!(submitting || uploading)"
    @update:model-value="(val: boolean) => { if (!(submitting || uploading)) emit('update:modelValue', val) }"
  >
    <el-alert
      type="info"
      :closable="false"
      show-icon
      :title="`举报对象：${targetTitle}`"
      description="您上传的聊天/面交截图将存放在私有加密桶中，仅举报本人与管理员可通过 5 分钟短效签发链接查验。"
      class="mb-12"
    />

    <el-form label-position="top">
      <el-form-item label="举报原因（必选，最多 64 字）">
        <el-select v-model="form.reason" placeholder="请选择举报原因" style="width: 100%" allow-create filterable>
          <el-option
            v-for="r in targetType === 'ITEM' ? ITEM_REASONS : ORDER_REASONS"
            :key="r"
            :label="r"
            :value="r"
          />
        </el-select>
      </el-form-item>

      <el-form-item label="详细说明（选填，最多 500 字）">
        <el-input
          v-model="form.detail"
          type="textarea"
          :rows="3"
          maxlength="500"
          show-word-limit
          placeholder="请描述具体时间、经过或纠纷诉求，便于管理员快速核实..."
        />
      </el-form-item>

      <el-form-item label="凭证截图（选填，最多 4 张，JPG/PNG/WebP ≤ 5MB）">
        <div class="evidence-row">
          <div v-for="(ev, idx) in evidences" :key="ev.key" class="ev-thumb">
            <img :src="ev.previewUrl" alt="evidence" />
            <button type="button" class="remove-btn" :disabled="uploading || submitting" @click="removeEvidence(idx)">×</button>
          </div>
          <label v-if="evidences.length < 4" class="upload-box" :class="{ disabled: uploading || submitting }">
            <input
              type="file"
              accept="image/jpeg,image/png,image/webp"
              multiple
              hidden
              :disabled="uploading || submitting"
              @change="handleFileChange"
            />
            <span>{{ uploading ? '上传中...' : '+ 上传凭证' }}</span>
          </label>
        </div>
      </el-form-item>

      <TurnstileWidget v-if="modelValue" ref="turnstileRef" v-model="form.turnstileToken" action="report" />
    </el-form>

    <template #footer>
      <el-button :disabled="submitting || uploading" @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="danger" :loading="submitting" :disabled="uploading" @click="handleSubmit">
        提交举报
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.mb-12 { margin-bottom: 12px; }
.evidence-row {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.ev-thumb {
  position: relative;
  width: 78px;
  height: 78px;
  border-radius: 6px;
  overflow: hidden;
  border: 1px solid var(--campus-border);
}
.ev-thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.remove-btn {
  position: absolute;
  top: 2px;
  right: 2px;
  width: 20px;
  height: 20px;
  border: none;
  border-radius: 50%;
  background: rgba(15, 23, 42, 0.7);
  color: #fff;
  cursor: pointer;
  line-height: 18px;
}
.upload-box {
  width: 78px;
  height: 78px;
  border: 1px dashed #94a3b8;
  border-radius: 6px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  color: #475569;
  cursor: pointer;
}
.upload-box.disabled {
  opacity: 0.6;
  cursor: not-allowed;
}
.upload-box:hover:not(.disabled) {
  border-color: var(--campus-primary);
  color: var(--campus-primary);
}
</style>
