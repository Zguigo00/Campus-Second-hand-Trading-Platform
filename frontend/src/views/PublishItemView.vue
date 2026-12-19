<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  CONDITION_LABELS,
  createItemApi,
  fetchItemDetailApi,
  updateItemApi,
  type ItemCondition
} from '@/api/items'
import { uploadFileDirectly } from '@/api/media'
import { fetchBootstrapReference, type BootstrapReference } from '@/api/reference'
import { useAuthStore } from '@/stores/auth'
import { evaluateEditAccess, minEditableStock } from './publishGuard'
import TurnstileWidget from '@/components/TurnstileWidget.vue'
import { isTurnstileConfigured } from '@/components/turnstile'

interface UploadedImage {
  key: string
  url: string
}

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const editId = computed(() => (route.params.id ? Number(route.params.id) : null))
const isEditMode = computed(() => editId.value !== null && Number.isFinite(editId.value))
const turnstileEnabled = isTurnstileConfigured(import.meta.env.VITE_TURNSTILE_SITE_KEY)
const turnstileRef = ref<InstanceType<typeof TurnstileWidget> | null>(null)

const loading = ref(false)
const uploading = ref(false)
const submitting = ref(false)
const lockedStock = ref(0)
const initialStock = ref(1)
const reference = ref<BootstrapReference>({ colleges: [], categories: [], pickupPoints: [] })
const images = ref<UploadedImage[]>([])

const form = reactive({
  title: '',
  description: '',
  price: 10,
  originalPrice: undefined as number | undefined,
  itemCondition: 'LIKE_NEW' as ItemCondition,
  categoryId: undefined as number | undefined,
  collegeId: undefined as number | undefined,
  pickupPointId: undefined as number | undefined,
  stock: 1,
  turnstileToken: ''
})

const conditionOptions = Object.entries(CONDITION_LABELS) as [ItemCondition, string][]
const isPartiallyLocked = computed(() => isEditMode.value && lockedStock.value > 0)
const stockMin = computed(() => (isEditMode.value ? minEditableStock(initialStock.value, lockedStock.value) : 1))

async function handleFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files || [])
  input.value = ''
  if (!files.length) return
  if (images.value.length + files.length > 9) {
    ElMessage.warning('最多上传 9 张商品图片')
    return
  }

  uploading.value = true
  try {
    for (const file of files) {
      const uploaded = await uploadFileDirectly(file, 'PUBLIC_ITEMS')
      images.value.push({
        key: uploaded.objectKey,
        url: uploaded.publicUrl || URL.createObjectURL(file)
      })
    }
    ElMessage.success('图片上传成功')
  } catch (err: unknown) {
    ElMessage.error((err as Error)?.message || '图片上传失败')
  } finally {
    uploading.value = false
  }
}

function removeImage(index: number) {
  images.value.splice(index, 1)
}

async function handleSubmit() {
  const title = form.title.trim()
  if (title.length < 2) {
    ElMessage.warning('请填写至少 2 个字的商品标题')
    return
  }
  if (!form.price || form.price < 0.01) {
    ElMessage.warning('请填写有效的商品标价')
    return
  }
  if (!form.categoryId) {
    ElMessage.warning('请选择商品分类')
    return
  }
  if (!isEditMode.value && turnstileEnabled && !form.turnstileToken) {
    ElMessage.warning('请先完成人机安全验证')
    return
  }

  submitting.value = true
  try {
    const resolvedCollegeId = typeof form.collegeId === 'number' ? form.collegeId : null
    const resolvedPickupPointId = typeof form.pickupPointId === 'number' ? form.pickupPointId : null
    const resolvedStock = typeof form.stock === 'number' ? form.stock : 1

    if (isEditMode.value && editId.value) {
      const updated = await updateItemApi(editId.value, {
        title,
        description: form.description.trim(),
        price: form.price,
        originalPrice: form.originalPrice ?? null,
        itemCondition: form.itemCondition,
        categoryId: form.categoryId,
        collegeId: resolvedCollegeId,
        pickupPointId: resolvedPickupPointId,
        stock: resolvedStock,
        imageKeys: images.value.map((i) => i.key)
      })
      ElMessage.success('商品已更新')
      router.push({ name: 'item-detail', params: { id: updated.id } })
    } else {
      const created = await createItemApi({
        title,
        description: form.description.trim(),
        price: form.price,
        originalPrice: form.originalPrice ?? null,
        itemCondition: form.itemCondition,
        categoryId: form.categoryId,
        collegeId: resolvedCollegeId,
        pickupPointId: resolvedPickupPointId,
        stock: resolvedStock,
        imageKeys: images.value.map((i) => i.key),
        turnstileToken: form.turnstileToken || undefined
      })
      ElMessage.success('发布成功')
      router.push({ name: 'item-detail', params: { id: created.id } })
    }
  } catch (err: unknown) {
    turnstileRef.value?.reset()
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '提交失败')
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  loading.value = true
  try {
    reference.value = await fetchBootstrapReference()
    if (isEditMode.value && editId.value) {
      const detail = await fetchItemDetailApi(editId.value)
      const access = evaluateEditAccess(detail, auth.user?.id)
      if (!access.allowed) {
        ElMessage.error(access.reason || '无权编辑此商品')
        router.replace({ name: 'item-detail', params: { id: detail.id } })
        return
      }
      form.title = detail.title
      form.description = detail.description || ''
      form.price = detail.price
      form.originalPrice = detail.originalPrice ?? undefined
      form.itemCondition = detail.itemCondition
      form.categoryId = detail.categoryId
      form.collegeId = detail.collegeId ?? undefined
      form.pickupPointId = detail.pickupPointId ?? undefined
      form.stock = detail.stock
      initialStock.value = detail.stock
      lockedStock.value = detail.lockedStock
      images.value = detail.imageKeys.map((key, idx) => ({
        key,
        url: detail.imageUrls[idx] || ''
      }))
    }
  } catch {
    ElMessage.error('加载初始化数据失败')
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <el-card shadow="never" v-loading="loading" class="publish-card">
    <template #header>
      <strong>{{ isEditMode ? '编辑闲置商品' : '发布闲置商品' }}</strong>
    </template>

    <el-alert
      v-if="isPartiallyLocked"
      type="warning"
      show-icon
      title="当前商品存在进行中的锁单交易（locked_stock > 0），为保障买家权益仅允许调增剩余库存，暂不可修改标题、价格与图片。"
      class="mb-16"
    />

    <el-form label-position="top" @submit.prevent="handleSubmit">
      <el-form-item label="商品标题" required>
        <el-input v-model="form.title" maxlength="120" show-word-limit :disabled="isPartiallyLocked" />
      </el-form-item>

      <el-row :gutter="16">
        <el-col :xs="24" :sm="8">
          <el-form-item label="标价（元 · 线下交易）" required>
            <el-input-number v-model="form.price" :min="0.01" :precision="2" :disabled="isPartiallyLocked" style="width: 100%" />
          </el-form-item>
        </el-col>
        <el-col :xs="24" :sm="8">
          <el-form-item label="原价（可选）">
            <el-input-number v-model="form.originalPrice" :min="0.01" :precision="2" :disabled="isPartiallyLocked" style="width: 100%" />
          </el-form-item>
        </el-col>
        <el-col :xs="24" :sm="8">
          <el-form-item label="可售数量（默认 1）">
            <el-input-number v-model="form.stock" :min="stockMin" :max="99" style="width: 100%" />
          </el-form-item>
        </el-col>
      </el-row>

      <el-row :gutter="16">
        <el-col :xs="24" :sm="6">
          <el-form-item label="分类" required>
            <el-select v-model="form.categoryId" placeholder="选择分类" :disabled="isPartiallyLocked" style="width: 100%">
              <el-option v-for="c in reference.categories" :key="c.id" :label="c.name" :value="c.id" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :xs="24" :sm="6">
          <el-form-item label="商品成色">
            <el-select v-model="form.itemCondition" :disabled="isPartiallyLocked" style="width: 100%">
              <el-option v-for="[k, label] in conditionOptions" :key="k" :label="label" :value="k" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :xs="24" :sm="6">
          <el-form-item label="所属学院（可选）">
            <el-select v-model="form.collegeId" clearable placeholder="选填" :disabled="isPartiallyLocked" style="width: 100%">
              <el-option v-for="c in reference.colleges" :key="c.id" :label="c.name" :value="c.id" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :xs="24" :sm="6">
          <el-form-item label="校内自提点（可选）">
            <el-select v-model="form.pickupPointId" clearable placeholder="不选则私聊约定" :disabled="isPartiallyLocked" style="width: 100%">
              <el-option v-for="p in reference.pickupPoints" :key="p.id" :label="p.name" :value="p.id" />
            </el-select>
          </el-form-item>
        </el-col>
      </el-row>

      <el-form-item label="详细描述（可选）">
        <el-input
          v-model="form.description"
          type="textarea"
          :rows="4"
          maxlength="2000"
          show-word-limit
          placeholder="选填：介绍购买时间、使用情况、附赠配件及方便面交的时间段..."
          :disabled="isPartiallyLocked"
        />
      </el-form-item>

      <el-form-item label="商品图片（可选，最多 9 张，支持 JPG / PNG / WebP，单张 ≤ 5MB）">
        <div class="upload-grid">
          <div v-for="(img, idx) in images" :key="img.key" class="img-tile">
            <img :src="img.url" alt="商品图" />
            <span v-if="idx === 0" class="cover-tag">封面</span>
            <el-button
              v-if="!isPartiallyLocked"
              size="small"
              type="danger"
              circle
              class="del-btn"
              @click="removeImage(idx)"
            >
              ×
            </el-button>
          </div>
          <label v-if="!isPartiallyLocked && images.length < 9" class="upload-trigger">
            <input type="file" accept="image/jpeg,image/png,image/webp" multiple hidden @change="handleFileChange" />
            <span>{{ uploading ? '上传中...' : '+ 上传图片' }}</span>
          </label>
        </div>
      </el-form-item>

      <TurnstileWidget
        v-if="!isEditMode"
        ref="turnstileRef"
        v-model="form.turnstileToken"
        action="publish_item"
      />

      <el-button type="primary" native-type="submit" :loading="submitting" size="large">
        {{ isEditMode ? '保存修改' : '发布商品' }}
      </el-button>
    </el-form>
  </el-card>
</template>

<style scoped>
.publish-card {
  max-width: 820px;
  margin: 0 auto;
}
.mb-16 {
  margin-bottom: 16px;
}
.upload-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
}
.img-tile {
  position: relative;
  width: 112px;
  height: 112px;
  border-radius: 8px;
  overflow: hidden;
  border: 1px solid var(--campus-border);
}
.img-tile img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.cover-tag {
  position: absolute;
  bottom: 0;
  left: 0;
  right: 0;
  background: rgba(24, 24, 27, 0.78);
  color: #fff;
  font-size: 11px;
  text-align: center;
  padding: 2px 0;
}
.del-btn {
  position: absolute;
  top: 4px;
  right: 4px;
}
.upload-trigger {
  width: 112px;
  height: 112px;
  border: 1px dashed #94a3b8;
  border-radius: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  color: var(--campus-muted);
  font-size: 13px;
}
.upload-trigger:hover {
  border-color: var(--campus-primary);
  color: var(--campus-primary);
}
</style>
