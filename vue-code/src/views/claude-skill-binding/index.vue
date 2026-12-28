<script setup lang="ts">
/**
 * Claude 技能商品绑定页
 * - 按账号/商品选择绑定的技能
 * - 支持多技能 + priority + 启用开关
 * - 覆盖式绑定（先删后插）
 */
import { ref, onMounted, computed } from 'vue'
import {
  listEnabledSkills, listBindingsWithSkill, bindSkills,
  type ClaudeSkill, type ClaudeSkillBindingWithSkill
} from '@/api/claude-skill'
import { getAccountList, type Account } from '@/api/account'
import { getGoodsList, type GoodsListResponse } from '@/api/goods'

const accounts = ref<Account[]>([])
const goodsList = ref<Array<{ xyGoodId: string; title: string; xianyuAccountId: number }>>([])
const skills = ref<ClaudeSkill[]>([])
const selectedAccountId = ref<number | null>(null)
const selectedGoodsId = ref<string | null>(null)
const bindings = ref<ClaudeSkillBindingWithSkill[]>([])
const loading = ref(false)

interface DraftItem {
  skillId: number
  priority: number
  enabled: number
  extraConfig: string
}

const draft = ref<DraftItem[]>([])

async function loadAccounts() {
  try {
    const res = await getAccountList()
    if (res.code === 200) {
      const data = res.data as any
      accounts.value = data?.accounts || []
    }
  } catch (e) {
    console.error('loadAccounts failed', e)
  }
}

async function loadGoods() {
  if (!selectedAccountId.value) {
    goodsList.value = []
    return
  }
  try {
    const res = await getGoodsList({
      xianyuAccountId: selectedAccountId.value,
      pageNum: 1,
      pageSize: 100,
      onlyOnSale: false
    })
    if (res.code === 200) {
      const data = res.data as GoodsListResponse | undefined
      const items = data?.itemsWithConfig || []
      goodsList.value = items
        .filter((it: any) => it.item)
        .map((it: any) => ({
          xyGoodId: it.item.xyGoodId,
          title: it.item.title,
          xianyuAccountId: it.item.xianyuAccountId
        }))
    }
  } catch (e) {
    console.error('loadGoods failed', e)
  }
}

async function loadSkills() {
  const res = await listEnabledSkills()
  if (res.code === 200) skills.value = res.data || []
}

async function loadBindings() {
  if (!selectedAccountId.value || !selectedGoodsId.value) {
    bindings.value = []
    draft.value = []
    return
  }
  loading.value = true
  try {
    const res = await listBindingsWithSkill(selectedAccountId.value, selectedGoodsId.value)
    if (res.code === 200) {
      bindings.value = res.data || []
      // 初始化 draft：用现有绑定填充；新技能追加空草稿
      draft.value = (res.data || []).map((b) => ({
        skillId: b.skillId,
        priority: b.priority,
        enabled: b.enabled,
        extraConfig: b.extraConfig || ''
      }))
    }
  } finally {
    loading.value = false
  }
}

function addSkill(skillId: number) {
  if (draft.value.find(d => d.skillId === skillId)) {
    alert('该技能已添加')
    return
  }
  draft.value.push({
    skillId,
    priority: draft.value.length === 0 ? 10 : 100 + draft.value.length,
    enabled: 1,
    extraConfig: ''
  })
}

function removeSkill(skillId: number) {
  draft.value = draft.value.filter(d => d.skillId !== skillId)
}

async function save() {
  if (!selectedAccountId.value || !selectedGoodsId.value) {
    alert('请先选择账号和商品')
    return
  }
  const items = draft.value.map(d => ({
    skillId: d.skillId,
    priority: d.priority,
    enabled: d.enabled,
    extraConfig: d.extraConfig || undefined
  }))
  const res = await bindSkills(selectedAccountId.value, selectedGoodsId.value, items)
  if (res.code === 200) {
    alert('绑定已保存')
    await loadBindings()
  } else {
    alert('保存失败：' + res.msg)
  }
}

function getSkillById(id: number) {
  return skills.value.find(s => s.id === id)
}

function onAccountChange() {
  selectedGoodsId.value = null
  draft.value = []
  bindings.value = []
  loadGoods()
}

function onGoodsChange() {
  loadBindings()
}

onMounted(async () => {
  await Promise.all([loadAccounts(), loadSkills()])
})
</script>

<template>
  <div class="binding-page">
    <header class="page-header">
      <h2>商品 Claude 技能绑定</h2>
      <p class="subtitle">买家拍下并付款后，对应商品绑定的 Claude 技能才会激活</p>
    </header>

    <div class="selectors">
      <div class="form-row">
        <label>账号</label>
        <select v-model="selectedAccountId" @change="onAccountChange">
          <option :value="null">请选择</option>
          <option v-for="a in accounts" :key="a.id" :value="a.id">{{ a.accountNote }}（{{ a.unb }}）</option>
        </select>
      </div>
      <div class="form-row">
        <label>商品</label>
        <select v-model="selectedGoodsId" :disabled="!selectedAccountId" @change="onGoodsChange">
          <option :value="null">请选择</option>
          <option v-for="g in goodsList" :key="g.xyGoodId" :value="g.xyGoodId">{{ g.title }}</option>
        </select>
      </div>
    </div>

    <div v-if="selectedGoodsId" class="binding-area">
      <div class="skill-picker">
        <h4>添加技能（已启用）</h4>
        <div class="skill-chips">
          <button
            v-for="s in skills"
            :key="s.id"
            :class="['chip', draft.find(d => d.skillId === s.id) ? 'chip-on' : '']"
            @click="addSkill(s.id)"
          >
            {{ s.skillName }}（{{ s.skillCode }}）
          </button>
          <p v-if="skills.length === 0" class="empty">暂无启用的 Claude 技能，请先在「Claude 技能」页启用</p>
        </div>
      </div>

      <div v-if="loading" class="loading">加载中…</div>

      <div v-else>
        <h4>当前绑定（{{ draft.length }} 个）</h4>
        <table v-if="draft.length > 0" class="binding-table">
          <thead>
            <tr>
              <th>技能</th>
              <th style="width:120px">优先级</th>
              <th style="width:100px">状态</th>
              <th>额外配置</th>
              <th style="width:80px">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="d in draft" :key="d.skillId">
              <td>
                <strong>{{ getSkillById(d.skillId)?.skillName }}</strong>
                <code class="ml-1">{{ getSkillById(d.skillId)?.skillCode }}</code>
              </td>
              <td><input v-model.number="d.priority" type="number" /></td>
              <td>
                <select v-model="d.enabled">
                  <option :value="1">启用</option>
                  <option :value="0">禁用</option>
                </select>
              </td>
              <td><input v-model="d.extraConfig" placeholder="覆盖默认 JSON" /></td>
              <td><button class="btn-danger" @click="removeSkill(d.skillId)">移除</button></td>
            </tr>
          </tbody>
        </table>
        <p v-else class="empty">该商品尚未绑定任何 Claude 技能（买家咨询时会走 DeepSeek 售前）</p>

        <div class="actions">
          <button class="btn-primary" :disabled="!selectedGoodsId" @click="save">保存绑定</button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.binding-page { padding: 20px; }
.page-header h2 { margin: 0 0 4px 0; font-size: 20px; }
.subtitle { color: #888; margin: 0 0 16px 0; font-size: 13px; }
.selectors { display: flex; gap: 16px; margin-bottom: 20px; }
.form-row { display: flex; flex-direction: column; gap: 4px; min-width: 280px; }
.form-row label { font-size: 13px; color: #606266; }
.form-row select, .form-row input { padding: 6px 8px; border: 1px solid #dcdfe6; border-radius: 3px; font-size: 13px; }
.skill-picker h4, .binding-area h4 { font-size: 14px; margin: 16px 0 8px 0; }
.skill-chips { display: flex; flex-wrap: wrap; gap: 8px; }
.chip { background: #f5f7fa; border: 1px solid #dcdfe6; padding: 4px 10px; border-radius: 12px; cursor: pointer; font-size: 13px; }
.chip-on { background: #ecf5ff; border-color: #409eff; color: #409eff; }
.binding-table { width: 100%; border-collapse: collapse; font-size: 13px; margin-top: 8px; }
.binding-table th, .binding-table td { padding: 8px 10px; border-bottom: 1px solid #ebeef5; text-align: left; }
.binding-table th { background: #f5f7fa; font-weight: 600; }
.binding-table input, .binding-table select { width: 100%; padding: 4px 6px; border: 1px solid #dcdfe6; border-radius: 3px; font-size: 13px; box-sizing: border-box; }
.empty { color: #999; padding: 16px 0; }
.actions { margin-top: 16px; }
.btn-primary { background: #409eff; color: #fff; border: 0; padding: 8px 18px; border-radius: 4px; cursor: pointer; }
.btn-primary:disabled { background: #c0c4cc; cursor: not-allowed; }
.btn-danger { background: #fef0f0; color: #f56c6c; border: 1px solid #fde2e2; padding: 4px 10px; border-radius: 3px; cursor: pointer; }
.ml-1 { margin-left: 6px; }
code { background: #f0f0f0; padding: 1px 4px; border-radius: 3px; font-family: monospace; font-size: 12px; }
.loading { padding: 20px; text-align: center; color: #888; }
</style>
