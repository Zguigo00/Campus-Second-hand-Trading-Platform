<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  listChatMessagesApi,
  listChatSessionsApi,
  markChatSessionReadApi,
  sendChatMessageApi,
  type ChatMessage,
  type ChatSession
} from '@/api/chat'
import { useAuthStore } from '@/stores/auth'
import { useRealtimeStore } from '@/stores/realtime'
import { formatDateTime } from './orderActions'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const realtime = useRealtimeStore()

const loadingSessions = ref(false)
const loadingMessages = ref(false)
const sending = ref(false)
const sessions = ref<ChatSession[]>([])
const activeSessionId = ref<number | null>(null)
const messages = ref<ChatMessage[]>([])
const draftContent = ref('')
const messageListRef = ref<HTMLElement | null>(null)

const activeSession = computed(
  () => sessions.value.find((s) => s.id === activeSessionId.value) || null
)

let sessionLoadSeq = 0
let msgLoadSeq = 0
let unsubscribeChat: (() => void) | null = null

async function scrollToBottom() {
  await nextTick()
  if (messageListRef.value) {
    messageListRef.value.scrollTop = messageListRef.value.scrollHeight
  }
}

async function loadSessions(preferredSessionId?: number | null) {
  const seq = ++sessionLoadSeq
  loadingSessions.value = true
  try {
    const list = await listChatSessionsApi()
    if (seq !== sessionLoadSeq) return
    sessions.value = list

    const querySessionId = Number(route.query.sessionId)
    const targetId =
      preferredSessionId ??
      (Number.isInteger(querySessionId) && querySessionId > 0 ? querySessionId : null) ??
      activeSessionId.value ??
      list[0]?.id ??
      null

    if (targetId && list.some((s) => s.id === targetId)) {
      if (activeSessionId.value !== targetId || messages.value.length === 0) {
        await selectSession(targetId)
      }
    } else if (list.length === 0) {
      activeSessionId.value = null
      realtime.setActiveChatSession(null)
      messages.value = []
    }
  } catch (err: unknown) {
    if (seq !== sessionLoadSeq) return
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '加载私聊列表失败')
  } finally {
    if (seq === sessionLoadSeq) {
      loadingSessions.value = false
    }
  }
}

async function selectSession(sessionId: number) {
  activeSessionId.value = sessionId
  realtime.setActiveChatSession(sessionId)
  messages.value = []
  if (Number(route.query.sessionId) !== sessionId) {
    router.replace({ name: 'chat', query: { sessionId: String(sessionId) } })
  }

  const seq = ++msgLoadSeq
  loadingMessages.value = true
  try {
    const page = await listChatMessagesApi(sessionId, 1, 50)
    if (seq !== msgLoadSeq) return
    messages.value = page.records
    await scrollToBottom()

    const session = sessions.value.find((s) => s.id === sessionId)
    if (session && session.unreadCount > 0) {
      await markChatSessionReadApi(sessionId)
      if (seq !== msgLoadSeq) return
      session.unreadCount = 0
      void realtime.refreshUnreadCounts()
    }
  } catch (err: unknown) {
    if (seq !== msgLoadSeq) return
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '加载消息记录失败')
  } finally {
    if (seq === msgLoadSeq) {
      loadingMessages.value = false
    }
  }
}

async function handleSend() {
  const targetSessionId = activeSessionId.value
  if (!targetSessionId || sending.value) return
  const content = draftContent.value.trim()
  if (!content) return
  sending.value = true
  try {
    const sent = await sendChatMessageApi(targetSessionId, content)
    updateSessionSummary(sent, false)
    if (activeSessionId.value === targetSessionId) {
      draftContent.value = ''
      appendMessageDeduplicated(sent)
      await scrollToBottom()
    }
  } catch (err: unknown) {
    const msg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message
    ElMessage.error(msg || '发送失败')
  } finally {
    sending.value = false
  }
}

function appendMessageDeduplicated(msg: ChatMessage) {
  if (!messages.value.some((m) => m.id === msg.id)) {
    messages.value.push(msg)
  }
}

function updateSessionSummary(msg: ChatMessage, incrementUnread: boolean) {
  const idx = sessions.value.findIndex((s) => s.id === msg.sessionId)
  if (idx === -1) {
    void loadSessions(activeSessionId.value)
    return
  }
  const target = sessions.value[idx]
  target.lastMessagePreview = msg.content
  target.lastMessageAt = msg.createdAt
  if (incrementUnread) {
    target.unreadCount += 1
  }
  if (idx > 0) {
    sessions.value.splice(idx, 1)
    sessions.value.unshift(target)
  }
}

function handleIncomingChatMessage(msg: ChatMessage) {
  const isMine = auth.user?.id === msg.senderId
  if (activeSessionId.value === msg.sessionId) {
    appendMessageDeduplicated(msg)
    updateSessionSummary(msg, false)
    void scrollToBottom()
    if (!isMine) {
      void markChatSessionReadApi(msg.sessionId)
        .then(() => realtime.refreshUnreadCounts())
        .catch(() => {})
    }
  } else {
    updateSessionSummary(msg, !isMine)
  }
}

watch(
  () => route.query.sessionId,
  (val) => {
    const id = Number(val)
    if (Number.isInteger(id) && id > 0 && id !== activeSessionId.value) {
      if (sessions.value.some((s) => s.id === id)) {
        void selectSession(id)
      } else {
        void loadSessions(id)
      }
    }
  }
)

onMounted(() => {
  unsubscribeChat = realtime.onChatMessage(handleIncomingChatMessage)
  void loadSessions()
})

onUnmounted(() => {
  unsubscribeChat?.()
  unsubscribeChat = null
  realtime.setActiveChatSession(null)
})
</script>

<template>
  <el-card shadow="never" class="chat-shell" body-style="padding: 0">
    <div class="chat-grid">
      <aside class="session-list" v-loading="loadingSessions">
        <div class="pane-header">
          <span>私聊会话</span>
          <el-tag size="small" :type="realtime.connected ? 'success' : 'info'">
            {{ realtime.connected ? '实时在线' : '重连中' }}
          </el-tag>
        </div>

        <el-empty v-if="!loadingSessions && sessions.length === 0" description="暂无私聊会话" :image-size="64" />

        <div
          v-for="s in sessions"
          :key="s.id"
          class="session-item"
          :class="{ active: s.id === activeSessionId }"
          @click="selectSession(s.id)"
        >
          <img v-if="s.itemCoverUrl" :src="s.itemCoverUrl" :alt="s.itemTitle" class="session-thumb" />
          <div v-else class="session-thumb placeholder">闲置</div>

          <div class="session-meta">
            <div class="session-top">
              <span class="counterparty">{{ s.counterpartyNickname }}</span>
              <el-badge v-if="s.unreadCount > 0" :value="s.unreadCount" />
            </div>
            <div class="session-item-title">{{ s.itemTitle }}</div>
            <div class="session-preview">{{ s.lastMessagePreview || '点击开始沟通面交细节' }}</div>
          </div>
        </div>
      </aside>

      <section class="conversation-pane">
        <template v-if="activeSession">
          <div class="pane-header conversation-header">
            <div>
              <strong>{{ activeSession.counterpartyNickname }}</strong>
              <span class="credit-pill">信用分 {{ activeSession.counterpartyCreditScore ?? 100 }}</span>
              <div class="sub-item-line">
                关联商品：
                <router-link :to="{ name: 'item-detail', params: { id: activeSession.itemId } }" class="item-link">
                  {{ activeSession.itemTitle }}
                </router-link>
                <span v-if="activeSession.itemPrice !== null" class="item-price">¥{{ activeSession.itemPrice }}</span>
              </div>
            </div>
          </div>

          <div ref="messageListRef" class="message-list" v-loading="loadingMessages">
            <el-empty v-if="!loadingMessages && messages.length === 0" description="发条消息咨询成色或约面交吧" :image-size="64" />
            <div
              v-for="m in messages"
              :key="m.id"
              class="msg-row"
              :class="{ mine: m.senderId === auth.user?.id }"
            >
              <div class="msg-bubble">
                <div class="msg-text">{{ m.content }}</div>
                <div class="msg-time">{{ formatDateTime(m.createdAt) }}</div>
              </div>
            </div>
          </div>

          <div class="composer">
            <el-input
              v-model="draftContent"
              type="textarea"
              :rows="2"
              maxlength="1000"
              show-word-limit
              placeholder="输入消息（Ctrl+Enter 发送）"
              @keydown.ctrl.enter.prevent="handleSend"
            />
            <el-button type="primary" :loading="sending" :disabled="!draftContent.trim()" @click="handleSend">
              发送
            </el-button>
          </div>
        </template>

        <div v-else class="empty-conversation">
          <el-empty description="请选择左侧会话，或从商品详情页发起私聊" />
        </div>
      </section>
    </div>
  </el-card>
</template>

<style scoped>
.chat-shell {
  overflow: hidden;
}
.chat-grid {
  display: grid;
  grid-template-columns: 310px 1fr;
  min-height: 580px;
  max-height: 75vh;
}
.session-list {
  border-right: 1px solid var(--campus-border);
  overflow-y: auto;
  background: #fafafa;
}
.pane-header {
  padding: 14px 18px;
  border-bottom: 1px solid var(--campus-border);
  background: #ffffff;
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
}
.session-item {
  display: flex;
  gap: 12px;
  padding: 13px 16px;
  cursor: pointer;
  border-bottom: 1px solid var(--campus-border);
  transition: background-color 0.15s ease;
}
.session-item:hover {
  background: var(--campus-subtle);
}
.session-item.active {
  background: #ffffff;
  box-shadow: inset 3px 0 0 var(--campus-primary);
}
.session-thumb {
  width: 48px;
  height: 48px;
  border-radius: 6px;
  object-fit: cover;
  flex-shrink: 0;
}
.session-thumb.placeholder {
  background: #e2e8f0;
  color: #64748b;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
}
.session-meta {
  min-width: 0;
  flex: 1;
}
.session-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}
.counterparty {
  font-weight: 600;
  font-size: 14px;
  color: var(--campus-ink);
}
.session-item-title {
  font-size: 12px;
  color: #475569;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  margin-top: 2px;
}
.session-preview {
  font-size: 12px;
  color: var(--campus-muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  margin-top: 2px;
}
.conversation-pane {
  display: flex;
  flex-direction: column;
  min-height: 0;
  background: #fff;
}
.conversation-header {
  font-weight: 400;
}
.credit-pill {
  margin-left: 8px;
  font-size: 11px;
  color: var(--campus-secondary);
  background: var(--campus-subtle);
  padding: 2px 9px;
  border-radius: 999px;
}
.sub-item-line {
  font-size: 12px;
  color: var(--campus-muted);
  margin-top: 4px;
}
.item-link {
  color: var(--campus-ink);
  font-weight: 500;
  text-decoration: none;
}
.item-link:hover {
  text-decoration: underline;
}
.item-price {
  margin-left: 6px;
  color: var(--campus-ink);
  font-weight: 600;
}
.message-list {
  flex: 1;
  overflow-y: auto;
  padding: 18px;
  background: #fafafa;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.msg-row {
  display: flex;
  justify-content: flex-start;
}
.msg-row.mine {
  justify-content: flex-end;
}
.msg-bubble {
  max-width: 72%;
  padding: 10px 14px;
  border-radius: 14px;
  background: #ffffff;
  border: 1px solid var(--campus-border);
  color: var(--campus-ink);
}
.msg-row.mine .msg-bubble {
  background: var(--campus-primary);
  border-color: var(--campus-primary);
  color: #ffffff;
}
.msg-text {
  white-space: pre-wrap;
  word-break: break-word;
  line-height: 1.5;
  font-size: 14px;
}
.msg-time {
  margin-top: 4px;
  font-size: 11px;
  color: var(--campus-muted);
  text-align: right;
}
.msg-row.mine .msg-time {
  color: rgba(255, 255, 255, 0.65);
}
.composer {
  display: flex;
  gap: 10px;
  padding: 12px 16px;
  border-top: 1px solid var(--campus-border);
  align-items: flex-end;
}
.empty-conversation {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
}
@media (max-width: 768px) {
  .chat-grid {
    grid-template-columns: 1fr;
    max-height: none;
  }
  .session-list {
    max-height: 240px;
    border-right: none;
    border-bottom: 1px solid var(--campus-border);
  }
  .message-list {
    min-height: 320px;
  }
}
</style>
