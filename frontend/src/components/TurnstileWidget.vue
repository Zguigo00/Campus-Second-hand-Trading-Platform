<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import {
  isTurnstileConfigured,
  loadTurnstileScript,
  resetTurnstileWidget,
  type TurnstileApi
} from './turnstile'

const props = defineProps<{
  action: string
  modelValue: string
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', token: string): void
}>()

const siteKey = import.meta.env.VITE_TURNSTILE_SITE_KEY || ''
const enabled = computed(() => isTurnstileConfigured(siteKey))
const containerRef = ref<HTMLElement | null>(null)
const widgetId = ref<string | null>(null)
let apiRef: TurnstileApi | undefined

onMounted(async () => {
  if (!enabled.value || !containerRef.value) {
    return
  }
  try {
    apiRef = await loadTurnstileScript()
    if (apiRef?.render && containerRef.value) {
      widgetId.value = apiRef.render(containerRef.value, {
        sitekey: siteKey.trim(),
        action: props.action,
        callback: (token: string) => emit('update:modelValue', token),
        'expired-callback': () => emit('update:modelValue', ''),
        'error-callback': () => emit('update:modelValue', '')
      })
    }
  } catch {
    emit('update:modelValue', '')
  }
})

onBeforeUnmount(() => {
  if (apiRef?.remove && widgetId.value) {
    apiRef.remove(widgetId.value)
  }
})

function reset() {
  emit('update:modelValue', '')
  resetTurnstileWidget(apiRef, widgetId.value)
}

defineExpose({ reset, enabled })
</script>

<template>
  <div v-if="enabled" class="turnstile-slot">
    <div ref="containerRef"></div>
  </div>
</template>

<style scoped>
.turnstile-slot {
  margin-bottom: 16px;
  display: flex;
  justify-content: center;
}
</style>
