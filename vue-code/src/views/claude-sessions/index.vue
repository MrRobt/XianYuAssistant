<template>
  <div class="cs-page">
    <div class="cs-page__header">
      <h2 class="cs-page__title">Claude 会话记录</h2>
      <p class="cs-page__desc">查看售后（CLI 模式）的多轮对话；按账号/商品/买家过滤。</p>
    </div>

    <div class="cs-page__filters">
      <div class="cs-page__field">
        <label>账号</label>
        <select v-model="filterAccountId" @change="reload">
          <option :value="null">全部账号</option>
          <option v-for="a in accounts" :key="a.id" :value="a.id">{{ a.accountNote || ('账号' + a.id) }}</option>
        </select>
      </div>
      <div class="cs-page__field">
        <label>商品 ID</label>
        <input v-model="filterXyGoodsId" placeholder="选填" />
      </div>
      <div class="cs-page__field">
        <label>买家 userId</label>
        <input v-model="filterBuyerUserId" placeholder="选填" />
      </div>
      <button class="cs-page__btn cs-page__btn--primary" @click="reload">查询</button>
    </div>

    <div class="cs-page__main">
      <!-- 左：会话列表 -->
      <div class="cs-page__list">
        <div class="cs-page__list-header">
          <span>共 {{ total }} 个会话</span>
        </div>
        <div class="cs-page__list-body">
          <div v-for="s in sessions" :key="s.id"
               class="cs-page__list-item"
               :class="{ 'cs-page__list-item--active': currentSessionId === s.id }"
               @click="selectSession(s)">
            <div class="cs-page__list-item-line1">
              <span class="cs-page__tag">#{{ s.id }}</span>
              <span class="cs-page__time">{{ formatTime(s.lastActiveAt) }}</span>
            </div>
            <div class="cs-page__list-item-line2">
              <span>账号{{ s.xianyuAccountId }}</span>
              <span class="cs-page__sep">·</span>
              <code>{{ truncate(s.xyGoodsId, 12) }}</code>
              <span class="cs-page__sep">·</span>
              <code>{{ truncate(s.buyerUserId, 12) }}</code>
            </div>
            <div class="cs-page__list-item-line3">
              <span class="cs-page__muted">skill: {{ s.skillCode || '-' }}</span>
              <span class="cs-page__sep">·</span>
              <span class="cs-page__muted">msg: {{ s.messageCount ?? 0 }}</span>
            </div>
          </div>
          <div v-if="sessions.length === 0" class="cs-page__empty">暂无会话</div>
        </div>
        <div class="cs-page__pagination">
          <button class="cs-page__btn" :disabled="pageNum <= 1" @click="pageNum--; reload()">上一页</button>
          <span>{{ pageNum }} / {{ totalPages }}</span>
          <button class="cs-page__btn" :disabled="pageNum >= totalPages" @click="pageNum++; reload()">下一页</button>
        </div>
      </div>

      <!-- 右：消息详情 -->
      <div class="cs-page__detail">
        <div v-if="!currentSessionId" class="cs-page__detail-empty">
          请选择左侧会话查看消息
        </div>
        <div v-else>
          <div class="cs-page__detail-header">
            会话 #{{ currentSessionId }}  ·  {{ messages.length }} 条消息
          </div>
          <div class="cs-page__detail-body">
            <div v-for="m in messages" :key="m.id"
                 class="cs-page__msg"
                 :class="`cs-page__msg--${m.role}`">
              <div class="cs-page__msg-meta">
                <span class="cs-page__msg-role">{{ roleLabel(m.role) }}</span>
                <span v-if="m.toolName" class="cs-page__msg-tool">tool: {{ m.toolName }}</span>
                <span class="cs-page__msg-time">{{ formatTime(m.createdAt) }}</span>
              </div>
              <div class="cs-page__msg-content">{{ m.content }}</div>
            </div>
            <div v-if="messages.length === 0" class="cs-page__empty">暂无消息</div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { toast } from '@/utils/toast'
import { getAccountList } from '@/api/account'
import { listSessions, getSessionMessages, type ClaudeSessionItem, type ClaudeSessionMessage } from '@/api/claude-sessions'

interface AccountItem { id: number; accountNote?: string }

const accounts = ref<AccountItem[]>([])
const sessions = ref<ClaudeSessionItem[]>([])
const messages = ref<ClaudeSessionMessage[]>([])

const filterAccountId = ref<number | null>(null)
const filterXyGoodsId = ref<string>('')
const filterBuyerUserId = ref<string>('')

const pageNum = ref(1)
const pageSize = ref(20)
const total = ref(0)
const currentSessionId = ref<number | null>(null)

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize.value)))

async function loadAccounts() {
  try {
    const res: any = await getAccountList()
    if (res.code === 200 && Array.isArray(res.data)) accounts.value = res.data
  } catch {}
}

async function reload() {
  if (pageNum.value < 1) pageNum.value = 1
  try {
    const res: any = await listSessions({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      accountId: filterAccountId.value ?? undefined,
      xyGoodsId: filterXyGoodsId.value.trim() || undefined,
      buyerUserId: filterBuyerUserId.value.trim() || undefined
    })
    if (res.code === 200 && res.data) {
      sessions.value = res.data.list || []
      total.value = res.data.total || 0
    }
  } catch (e) {
    toast.error('加载会话失败')
  }
}

async function selectSession(s: ClaudeSessionItem) {
  currentSessionId.value = s.id
  messages.value = []
  try {
    const res: any = await getSessionMessages({ sessionId: s.id })
    if (res.code === 200 && Array.isArray(res.data)) messages.value = res.data
  } catch {
    toast.error('加载消息失败')
  }
}

function roleLabel(role: string): string {
  if (role === 'user') return '买家'
  if (role === 'assistant') return 'Claude'
  if (role === 'system') return '系统'
  if (role === 'tool') return '工具'
  return role
}

function formatTime(t?: string): string {
  if (!t) return ''
  // 已是 "yyyy-MM-dd HH:mm:ss.SSS" 或 ISO，做简单展示
  return t.length > 19 ? t.substring(0, 19) : t
}

function truncate(s: string, n: number): string {
  if (!s) return ''
  return s.length > n ? s.substring(0, n) + '…' : s
}

onMounted(async () => {
  await loadAccounts()
  await reload()
})
</script>

<style scoped>
.cs-page { padding: 20px; height: calc(100vh - 100px); display: flex; flex-direction: column; }
.cs-page__header { margin-bottom: 16px; }
.cs-page__title { font-size: 20px; font-weight: 600; margin: 0 0 8px 0; }
.cs-page__desc { font-size: 13px; color: #888; margin: 0; }

.cs-page__filters { display: flex; align-items: center; gap: 16px; margin-bottom: 16px; flex-wrap: wrap; }
.cs-page__field { display: flex; align-items: center; gap: 8px; }
.cs-page__field label { font-size: 13px; color: #555; }
.cs-page__field input,
.cs-page__field select {
  padding: 6px 10px;
  border: 1px solid #d4d4d8;
  border-radius: 4px;
  font-size: 13px;
  min-width: 160px;
  background: #fff;
}
.cs-page__field input:focus,
.cs-page__field select:focus { outline: none; border-color: #3b82f6; }

.cs-page__btn {
  padding: 6px 14px;
  border: 1px solid #d4d4d8;
  border-radius: 4px;
  background: #fff;
  cursor: pointer;
  font-size: 13px;
}
.cs-page__btn:hover { border-color: #3b82f6; color: #3b82f6; }
.cs-page__btn:disabled { opacity: 0.5; cursor: not-allowed; }
.cs-page__btn--primary { background: #3b82f6; color: #fff; border-color: #3b82f6; }
.cs-page__btn--primary:hover { background: #2563eb; }

.cs-page__main { flex: 1; display: grid; grid-template-columns: 360px 1fr; gap: 16px; min-height: 0; }
.cs-page__list, .cs-page__detail { background: #fff; border: 1px solid #e4e4e7; border-radius: 6px; display: flex; flex-direction: column; min-height: 0; }
.cs-page__list-header { padding: 12px; border-bottom: 1px solid #f4f4f5; font-size: 13px; color: #555; }
.cs-page__list-body { flex: 1; overflow-y: auto; }
.cs-page__list-item { padding: 10px 12px; border-bottom: 1px solid #f4f4f5; cursor: pointer; }
.cs-page__list-item:hover { background: #fafbfc; }
.cs-page__list-item--active { background: #eff6ff; }
.cs-page__list-item-line1 { display: flex; justify-content: space-between; align-items: center; font-size: 12px; }
.cs-page__list-item-line2 { font-size: 13px; margin: 4px 0; }
.cs-page__list-item-line3 { font-size: 12px; color: #888; }
.cs-page__tag { background: #e0f2fe; color: #0369a1; padding: 1px 6px; border-radius: 3px; font-weight: 600; }
.cs-page__time { color: #888; }
.cs-page__sep { margin: 0 4px; color: #ccc; }
.cs-page__muted { color: #888; }
.cs-page__empty { text-align: center; color: #999; padding: 40px 0; font-size: 13px; }
.cs-page__pagination { padding: 10px; display: flex; align-items: center; justify-content: center; gap: 12px; border-top: 1px solid #f4f4f5; font-size: 13px; }
code { background: #f4f4f5; padding: 1px 4px; border-radius: 3px; font-size: 11px; font-family: monospace; }

.cs-page__detail { padding: 0; }
.cs-page__detail-empty { padding: 60px 20px; text-align: center; color: #888; font-size: 14px; }
.cs-page__detail-header { padding: 12px; border-bottom: 1px solid #f4f4f5; font-size: 13px; color: #555; background: #fafafa; }
.cs-page__detail-body { flex: 1; overflow-y: auto; padding: 16px; }

.cs-page__msg { margin-bottom: 16px; }
.cs-page__msg-meta { display: flex; align-items: center; gap: 8px; font-size: 12px; color: #888; margin-bottom: 4px; }
.cs-page__msg-role { font-weight: 600; }
.cs-page__msg-content { padding: 10px 14px; border-radius: 6px; font-size: 13px; line-height: 1.6; white-space: pre-wrap; word-break: break-word; }
.cs-page__msg--user .cs-page__msg-content { background: #eff6ff; border-left: 3px solid #3b82f6; }
.cs-page__msg--assistant .cs-page__msg-content { background: #f0fdf4; border-left: 3px solid #10b981; }
.cs-page__msg--system .cs-page__msg-content { background: #fef3c7; border-left: 3px solid #f59e0b; }
.cs-page__msg--tool .cs-page__msg-content { background: #f4f4f5; border-left: 3px solid #71717a; font-family: monospace; font-size: 12px; }
.cs-page__msg--user .cs-page__msg-role { color: #3b82f6; }
.cs-page__msg--assistant .cs-page__msg-role { color: #10b981; }
.cs-page__msg--system .cs-page__msg-role { color: #f59e0b; }
.cs-page__msg--tool .cs-page__msg-role { color: #71717a; }
.cs-page__msg-tool { background: #e4e4e7; padding: 1px 6px; border-radius: 3px; }
</style>