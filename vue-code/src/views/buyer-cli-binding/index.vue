<template>
  <div class="buyer-cli-page">
    <div class="buyer-cli-page__header">
      <h2 class="buyer-cli-page__title">买家 CLI 绑定</h2>
      <p class="buyer-cli-page__desc">web 版闲鱼不支持订单查询。从"消息管理"自动捕获聊过的买家，挑一个直接绑定到 Claude 渠道，命中后自动接待。</p>
    </div>

    <div class="buyer-cli-page__filters">
      <div class="buyer-cli-page__field">
        <label>账号</label>
        <select v-model="filterAccountId" @change="onFilterAccountChange">
          <option :value="null">全部账号</option>
          <option v-for="a in accounts" :key="a.id" :value="a.id">{{ a.accountNote || ('账号' + a.id) }}</option>
        </select>
      </div>
      <div class="buyer-cli-page__field">
        <label>商品</label>
        <select v-model="filterXyGoodsId" :disabled="!filterAccountId">
          <option value="">全部商品</option>
          <option v-for="g in goods" :key="g.xyGoodId" :value="g.xyGoodId">{{ g.title || g.xyGoodId }}</option>
        </select>
      </div>
      <button class="buyer-cli-page__btn buyer-cli-page__btn--primary" @click="reload">查询</button>
      <button class="buyer-cli-page__btn" @click="openCreate">+ 新增绑定</button>
    </div>

    <div class="buyer-cli-page__table-wrap">
      <table class="buyer-cli-page__table">
        <thead>
          <tr>
            <th>账号</th>
            <th>商品</th>
            <th>买家昵称</th>
            <th>买家 userId</th>
            <th>备注</th>
            <th>启用</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="b in list" :key="b.accountId + ':' + b.xyGoodsId + ':' + b.buyerUserId">
            <td>{{ accountLabel(b.accountId) }}</td>
            <td>{{ goodsLabel(b.xyGoodsId) }}</td>
            <td>{{ b.buyerUserName || '-' }}</td>
            <td><code>{{ b.buyerUserId }}</code></td>
            <td>{{ b.note || '-' }}</td>
            <td>
              <label class="switch">
                <input type="checkbox" :checked="b.enabled === 1" @change="toggle(b, ($event.target as HTMLInputElement).checked)" />
                <span class="switch__slider"></span>
              </label>
            </td>
            <td>
              <button class="buyer-cli-page__btn buyer-cli-page__btn--danger" @click="remove(b)">删除</button>
            </td>
          </tr>
          <tr v-if="list.length === 0">
            <td colspan="7" class="buyer-cli-page__empty">暂无绑定</td>
          </tr>
        </tbody>
      </table>
    </div>

    <!-- 新增弹窗 -->
    <div v-if="showCreate" class="buyer-cli-page__modal-mask" @click.self="showCreate = false">
      <div class="buyer-cli-page__modal">
        <h3>新增绑定</h3>
        <div class="buyer-cli-page__form">
          <div class="buyer-cli-page__field">
            <label>账号 *</label>
            <select v-model="form.accountId" @change="onFormAccountChange">
              <option :value="null" disabled>请选择</option>
              <option v-for="a in accounts" :key="a.id" :value="a.id">{{ a.accountNote || ('账号' + a.id) }}</option>
            </select>
          </div>
          <div class="buyer-cli-page__field">
            <label>商品 *</label>
            <select v-model="form.xyGoodsId" :disabled="!form.accountId">
              <option value="" disabled>请选择</option>
              <option v-for="g in goods" :key="g.xyGoodId" :value="g.xyGoodId">{{ g.title || g.xyGoodId }}</option>
            </select>
          </div>
          <div class="buyer-cli-page__field">
            <label>买家（从历史聊天里选） *</label>
            <select v-model="selectedCandidateKey" :disabled="!form.xyGoodsId || loadingCandidates" @change="onCandidateChange">
              <option value="" disabled>{{ candidatesHint }}</option>
              <option v-for="c in candidates" :key="c.xyGoodsId + '::' + c.buyerUserId" :value="c.xyGoodsId + '::' + c.buyerUserId">
                {{ c.buyerUserName || c.buyerUserId }} ({{ formatTime(c.lastMessageTime) }} · {{ c.messageCount }} 条)
              </option>
              <option v-if="!candidatesLoading && candidates.length > 0" value="__manual__">— 手动输入 userId —</option>
            </select>
            <span v-if="candidatesLoading" class="buyer-cli-page__hint">正在从历史消息里捞…</span>
            <span v-else-if="!form.xyGoodsId" class="buyer-cli-page__hint">先选商品</span>
            <span v-else-if="candidates.length === 0" class="buyer-cli-page__hint">该商品下没有可绑定的买家（可能都绑过了，或没有收到过买家消息）</span>
          </div>

          <div v-if="showManualBuyer" class="buyer-cli-page__field">
            <label>买家 userId *</label>
            <input v-model="form.buyerUserId" placeholder="买家的闲鱼 userId（不知道时可去消息管理查）" />
          </div>
          <div v-if="showManualBuyer" class="buyer-cli-page__field">
            <label>买家昵称</label>
            <input v-model="form.buyerUserName" placeholder="可选" />
          </div>

          <div v-if="!showManualBuyer && form.buyerUserName" class="buyer-cli-page__field buyer-cli-page__field--readonly">
            <label>已选买家</label>
            <div class="buyer-cli-page__readonly">
              <strong>{{ form.buyerUserName }}</strong>
              <code>{{ form.buyerUserId }}</code>
            </div>
          </div>

          <div class="buyer-cli-page__field">
            <label>备注</label>
            <input v-model="form.note" placeholder="可选" />
          </div>
        </div>
        <div class="buyer-cli-page__modal-actions">
          <button class="buyer-cli-page__btn" @click="showCreate = false">取消</button>
          <button class="buyer-cli-page__btn buyer-cli-page__btn--primary" :disabled="!canSubmit" @click="submitCreate">保存</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted, watch } from 'vue'
import { toast } from '@/utils/toast'
import { showConfirm } from '@/utils/confirm'
import { getAccountList } from '@/api/account'
import { getGoodsList } from '@/api/goods'
import { listBindings, addBinding, toggleBinding, deleteBinding, listCandidates } from '@/api/buyer-cli-binding'

interface BindingItem {
  accountId: number
  xyGoodsId: string
  buyerUserId: string
  buyerUserName?: string
  enabled?: number
  note?: string
}
interface AccountItem { id: number; accountNote?: string }
interface GoodsItem { xyGoodId: string; title?: string }
interface CandidateItem {
  xyGoodsId: string
  buyerUserId: string
  buyerUserName: string
  lastMessageTime: number
  messageCount: number
}

const accounts = ref<AccountItem[]>([])
const goods = ref<GoodsItem[]>([])
const list = ref<BindingItem[]>([])
const candidates = ref<CandidateItem[]>([])
const candidatesLoading = ref(false)
const selectedCandidateKey = ref('')
const showManualBuyer = ref(false)

const filterAccountId = ref<number | null>(null)
const filterXyGoodsId = ref<string>('')

const showCreate = ref(false)
const form = ref({
  accountId: null as number | null,
  xyGoodsId: '',
  buyerUserId: '',
  buyerUserName: '',
  note: ''
})

const canSubmit = computed(() => {
  return form.value.accountId != null && !!form.value.xyGoodsId && form.value.buyerUserId.trim().length > 0
})

const candidatesHint = computed(() => {
  if (candidatesLoading.value) return '加载中…'
  if (!form.value.xyGoodsId) return '先选商品'
  return '请选择'
})

function accountLabel(id: number | null | undefined): string {
  if (id == null) return '-'
  const a = accounts.value.find(x => x.id === id)
  return a ? (a.accountNote || ('账号' + a.id)) : ('账号' + id)
}

function goodsLabel(id: string | null | undefined): string {
  if (!id) return '-'
  const g = goods.value.find(x => x.xyGoodId === id)
  return g ? (g.title || id) : id
}

function formatTime(t?: number | string): string {
  if (!t) return ''
  const n = typeof t === 'string' ? Number(t) : t
  if (!n || Number.isNaN(n)) return ''
  const d = new Date(n)
  const pad = (x: number) => String(x).padStart(2, '0')
  return `${d.getMonth() + 1}/${d.getDate()} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

async function loadAccounts() {
  try {
    const res: any = await getAccountList()
    // 兼容多种返回结构：{accounts:[...]} | 直接数组 | {data:[...]}
    const arr = Array.isArray(res.data) ? res.data
      : Array.isArray(res.data?.accounts) ? res.data.accounts
      : []
    accounts.value = arr
  } catch (e) {
    console.error('加载账号失败', e)
    accounts.value = []
  }
}

async function loadGoodsFor(accountId: number | null) {
  if (!accountId) { goods.value = []; return }
  try {
    const res: any = await getGoodsList({ xianyuAccountId: accountId, pageSize: 200 })
    // 兼容 {itemsWithConfig:[{item:...}]} | {items:[...]} | 直接数组
    let arr: GoodsItem[] = []
    if (Array.isArray(res.data?.itemsWithConfig)) {
      arr = res.data.itemsWithConfig.map((w: any) => w.item).filter(Boolean)
    } else if (Array.isArray(res.data?.items)) {
      arr = res.data.items
    } else if (Array.isArray(res.data)) {
      arr = res.data
    }
    goods.value = arr
  } catch (e) {
    console.error('加载商品失败', e)
    goods.value = []
  }
}

async function loadCandidates(accountId: number | null, xyGoodsId: string) {
  candidates.value = []
  selectedCandidateKey.value = ''
  showManualBuyer.value = false
  if (!accountId || !xyGoodsId) return
  candidatesLoading.value = true
  try {
    const res: any = await listCandidates({ accountId, xyGoodsId })
    if (res.code === 200 && Array.isArray(res.data)) {
      candidates.value = res.data
    }
  } catch (e) {
    console.error('加载候选买家失败', e)
  } finally {
    candidatesLoading.value = false
  }
}

function onFilterAccountChange() {
  filterXyGoodsId.value = ''
  loadGoodsFor(filterAccountId.value)
}

function onFormAccountChange() {
  form.value.xyGoodsId = ''
  form.value.buyerUserId = ''
  form.value.buyerUserName = ''
  loadGoodsFor(form.value.accountId)
}

watch(() => form.value.xyGoodsId, (v) => {
  if (showCreate.value && form.value.accountId && v) {
    loadCandidates(form.value.accountId, v)
  }
})

function onCandidateChange() {
  if (selectedCandidateKey.value === '__manual__') {
    showManualBuyer.value = true
    form.value.buyerUserId = ''
    form.value.buyerUserName = ''
    return
  }
  showManualBuyer.value = false
  const c = candidates.value.find(x => (x.xyGoodsId + '::' + x.buyerUserId) === selectedCandidateKey.value)
  if (c) {
    form.value.buyerUserId = c.buyerUserId
    form.value.buyerUserName = c.buyerUserName || ''
  }
}

async function reload() {
  try {
    const res: any = await listBindings({
      accountId: filterAccountId.value ?? undefined,
      xyGoodsId: filterXyGoodsId.value || undefined
    })
    if (res.code === 200 && Array.isArray(res.data)) {
      list.value = res.data
    }
  } catch (e) {
    toast.error('加载绑定失败')
  }
}

function openCreate() {
  form.value = { accountId: null, xyGoodsId: '', buyerUserId: '', buyerUserName: '', note: '' }
  selectedCandidateKey.value = ''
  candidates.value = []
  showManualBuyer.value = false
  showCreate.value = true
}

async function submitCreate() {
  if (!canSubmit.value) return
  try {
    const res: any = await addBinding({
      accountId: form.value.accountId!,
      xyGoodsId: form.value.xyGoodsId,
      buyerUserId: form.value.buyerUserId.trim(),
      buyerUserName: form.value.buyerUserName.trim() || undefined,
      note: form.value.note.trim() || undefined
    })
    if (res.code === 200) {
      toast.success('绑定成功')
      showCreate.value = false
      reload()
    } else {
      toast.error(res.msg || '保存失败')
    }
  } catch (e) {
    toast.error('保存失败')
  }
}

async function toggle(b: BindingItem, enabled: boolean) {
  try {
    const res: any = await toggleBinding({
      accountId: b.accountId,
      xyGoodsId: b.xyGoodsId,
      buyerUserId: b.buyerUserId,
      enabled: enabled ? 1 : 0
    })
    if (res.code === 200) {
      b.enabled = enabled ? 1 : 0
    } else {
      toast.error(res.msg || '操作失败')
      reload()
    }
  } catch (e) {
    toast.error('操作失败')
    reload()
  }
}

async function remove(b: BindingItem) {
  try {
    await showConfirm(`确认删除绑定（${b.buyerUserName || b.buyerUserId} @ ${b.xyGoodsId}）？`, '提示')
  } catch { return }
  try {
    const res: any = await deleteBinding({
      accountId: b.accountId,
      xyGoodsId: b.xyGoodsId,
      buyerUserId: b.buyerUserId
    })
    if (res.code === 200) {
      toast.success('已删除')
      reload()
    } else {
      toast.error(res.msg || '删除失败')
    }
  } catch (e) {
    toast.error('删除失败')
  }
}

onMounted(async () => {
  await loadAccounts()
  await reload()
})
</script>

<style scoped>
.buyer-cli-page { padding: 20px; }
.buyer-cli-page__header { margin-bottom: 20px; }
.buyer-cli-page__title { font-size: 20px; font-weight: 600; margin: 0 0 8px 0; }
.buyer-cli-page__desc { font-size: 13px; color: #888; margin: 0; }
.buyer-cli-page__filters { display: flex; align-items: center; gap: 16px; margin-bottom: 16px; flex-wrap: wrap; }
.buyer-cli-page__field { display: flex; align-items: center; gap: 8px; }
.buyer-cli-page__field label { font-size: 13px; color: #555; }
.buyer-cli-page__field input,
.buyer-cli-page__field select {
  padding: 6px 10px;
  border: 1px solid #d4d4d8;
  border-radius: 4px;
  font-size: 13px;
  min-width: 180px;
  background: #fff;
}
.buyer-cli-page__field input:focus,
.buyer-cli-page__field select:focus { outline: none; border-color: #3b82f6; }
.buyer-cli-page__hint { font-size: 12px; color: #888; margin-left: 4px; }
.buyer-cli-page__field--readonly .buyer-cli-page__readonly {
  display: flex; align-items: center; gap: 8px; padding: 6px 10px;
  background: #fafafa; border: 1px solid #e4e4e7; border-radius: 4px;
  font-size: 13px; min-height: 32px;
}

.buyer-cli-page__btn {
  padding: 6px 14px;
  border: 1px solid #d4d4d8;
  border-radius: 4px;
  background: #fff;
  cursor: pointer;
  font-size: 13px;
}
.buyer-cli-page__btn:hover { border-color: #3b82f6; color: #3b82f6; }
.buyer-cli-page__btn:disabled { opacity: 0.5; cursor: not-allowed; }
.buyer-cli-page__btn--primary { background: #3b82f6; color: #fff; border-color: #3b82f6; }
.buyer-cli-page__btn--primary:hover { background: #2563eb; }
.buyer-cli-page__btn--danger { color: #dc2626; border-color: #fca5a5; }
.buyer-cli-page__btn--danger:hover { background: #fef2f2; }

.buyer-cli-page__table-wrap {
  background: #fff;
  border: 1px solid #e4e4e7;
  border-radius: 6px;
  overflow: auto;
}
.buyer-cli-page__table { width: 100%; border-collapse: collapse; }
.buyer-cli-page__table th,
.buyer-cli-page__table td { padding: 10px 12px; text-align: left; font-size: 13px; border-bottom: 1px solid #f4f4f5; }
.buyer-cli-page__table th { background: #fafafa; font-weight: 600; color: #555; }
.buyer-cli-page__table tr:last-child td { border-bottom: none; }
.buyer-cli-page__table tr:hover td { background: #fafbfc; }
.buyer-cli-page__empty { text-align: center; color: #999; padding: 40px 0; }
code { background: #f4f4f5; padding: 2px 6px; border-radius: 3px; font-size: 12px; }

.switch { position: relative; display: inline-block; width: 36px; height: 20px; }
.switch input { opacity: 0; width: 0; height: 0; }
.switch__slider {
  position: absolute; cursor: pointer; top: 0; left: 0; right: 0; bottom: 0;
  background-color: #d4d4d8; transition: 0.2s; border-radius: 20px;
}
.switch__slider:before {
  position: absolute; content: ""; height: 14px; width: 14px;
  left: 3px; bottom: 3px; background-color: white; transition: 0.2s; border-radius: 50%;
}
.switch input:checked + .switch__slider { background-color: #10b981; }
.switch input:checked + .switch__slider:before { transform: translateX(16px); }

.buyer-cli-page__modal-mask {
  position: fixed; inset: 0; background: rgba(0,0,0,0.4);
  display: flex; align-items: center; justify-content: center; z-index: 100;
}
.buyer-cli-page__modal {
  background: #fff; padding: 24px; border-radius: 8px; min-width: 520px;
}
.buyer-cli-page__modal h3 { margin: 0 0 16px 0; font-size: 16px; }
.buyer-cli-page__form { display: flex; flex-direction: column; gap: 14px; }
.buyer-cli-page__form .buyer-cli-page__field { flex-direction: column; align-items: stretch; gap: 4px; }
.buyer-cli-page__form .buyer-cli-page__field input,
.buyer-cli-page__form .buyer-cli-page__field select { width: 100%; box-sizing: border-box; }
.buyer-cli-page__modal-actions { display: flex; gap: 8px; justify-content: flex-end; margin-top: 20px; }
</style>