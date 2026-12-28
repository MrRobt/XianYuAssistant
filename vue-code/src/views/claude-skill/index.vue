<script setup lang="ts">
/**
 * Claude 技能目录管理
 * - 6 条 seed 技能列表
 * - 编辑系统提示词 / 工具定义 / 默认模型
 * - 启用 / 禁用 / 删除
 * - 顶部 Claude 渠道状态条
 */
import { ref, onMounted, computed } from 'vue'
import {
  listSkills, getClaudeStatus, toggleSkill, deleteSkill,
  updateSkill, createSkill,
  type ClaudeSkill, type ClaudeStatus
} from '@/api/claude-skill'

const skills = ref<ClaudeSkill[]>([])
const status = ref<ClaudeStatus | null>(null)
const loading = ref(false)
const editing = ref<ClaudeSkill | null>(null)
const showEditDialog = ref(false)
const showCreateDialog = ref(false)
const newSkill = ref<Partial<ClaudeSkill>>({})

const skillTypeText: Record<number, string> = { 1: '工具调用', 2: 'Claude Code 编排', 3: '纯文本问答' }

const statusColor = computed(() => {
  if (!status.value) return '#999'
  return status.value.available ? '#67c23a' : '#e6a23c'
})

async function loadAll() {
  loading.value = true
  try {
    const [s1, s2] = await Promise.all([listSkills(), getClaudeStatus()])
    if (s1.code === 200) skills.value = s1.data || []
    if (s2.code === 200) status.value = s2.data || null
  } finally {
    loading.value = false
  }
}

async function handleToggle(s: ClaudeSkill) {
  const enabled = s.enabled === 1 ? 0 : 1
  const res = await toggleSkill(s.id, enabled)
  if (res.code === 200) {
    s.enabled = enabled
  }
}

async function handleDelete(s: ClaudeSkill) {
  if (s.isBuiltin === 1) {
    alert('内置技能不可删除')
    return
  }
  if (!confirm(`确认删除技能「${s.skillName}」？`)) return
  const res = await deleteSkill(s.id)
  if (res.code === 200) await loadAll()
}

function openEdit(s: ClaudeSkill) {
  editing.value = { ...s }
  showEditDialog.value = true
}

async function saveEdit() {
  if (!editing.value) return
  const res = await updateSkill(editing.value)
  if (res.code === 200) {
    showEditDialog.value = false
    await loadAll()
  } else {
    alert('保存失败：' + res.msg)
  }
}

function openCreate() {
  newSkill.value = {
    skillCode: '', skillName: '', skillType: 1, description: '',
    systemPrompt: '', defaultModel: 'claude-3-5-sonnet',
    maxToolCalls: 10, maxSessionMessages: 40, enabled: 1, isBuiltin: 0, sortOrder: 100
  }
  showCreateDialog.value = true
}

async function submitCreate() {
  if (!newSkill.value.skillCode || !newSkill.value.skillName) {
    alert('skillCode 和 skillName 必填')
    return
  }
  const res = await createSkill(newSkill.value)
  if (res.code === 200) {
    showCreateDialog.value = false
    await loadAll()
  } else {
    alert('创建失败：' + res.msg)
  }
}

onMounted(loadAll)
</script>

<template>
  <div class="claude-skill-page">
    <header class="page-header">
      <h2>Claude 技能目录</h2>
      <p class="subtitle">为已购商品绑定 Claude 技能，让 Claude 真正帮买家完成服务（售前仍走 DeepSeek）</p>
    </header>

    <section v-if="status" class="status-bar" :style="{ borderLeft: `4px solid ${statusColor}` }">
      <div>
        <strong>Claude 渠道：</strong>
        <span :style="{ color: statusColor }">{{ status.available ? '可用' : '不可用' }}</span>
        <span class="ml-2">{{ status.message }}</span>
      </div>
      <div class="status-meta">
        <span>Base URL: {{ status.baseUrl || '未配置' }}</span>
        <span>Model: {{ status.model }}</span>
      </div>
    </section>

    <div class="toolbar">
      <button class="btn-primary" @click="openCreate">+ 新增技能</button>
      <button class="btn-default" @click="loadAll">刷新</button>
    </div>

    <div v-if="loading" class="loading">加载中…</div>

    <table v-else class="skill-table">
      <thead>
        <tr>
          <th style="width:60px">ID</th>
          <th>Code</th>
          <th>名称</th>
          <th>类型</th>
          <th>默认模型</th>
          <th>工具数</th>
          <th>最大工具调用</th>
          <th>最大消息</th>
          <th>状态</th>
          <th>内置</th>
          <th style="width:240px">操作</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="s in skills" :key="s.id">
          <td>{{ s.id }}</td>
          <td><code>{{ s.skillCode }}</code></td>
          <td>{{ s.skillName }}</td>
          <td>{{ skillTypeText[s.skillType] || '-' }}</td>
          <td>{{ s.defaultModel }}</td>
          <td>{{ s.toolDefinitions ? '已配置' : '-' }}</td>
          <td>{{ s.maxToolCalls }}</td>
          <td>{{ s.maxSessionMessages }}</td>
          <td>
            <span :class="['tag', s.enabled === 1 ? 'tag-on' : 'tag-off']">
              {{ s.enabled === 1 ? '启用' : '禁用' }}
            </span>
          </td>
          <td>{{ s.isBuiltin === 1 ? '是' : '否' }}</td>
          <td>
            <button class="btn-link" @click="openEdit(s)">编辑</button>
            <button class="btn-link" @click="handleToggle(s)">
              {{ s.enabled === 1 ? '禁用' : '启用' }}
            </button>
            <button v-if="s.isBuiltin !== 1" class="btn-link btn-danger" @click="handleDelete(s)">删除</button>
          </td>
        </tr>
      </tbody>
    </table>

    <!-- 编辑对话框 -->
    <div v-if="showEditDialog && editing" class="modal-mask" @click.self="showEditDialog = false">
      <div class="modal">
        <h3>编辑技能：{{ editing.skillCode }}</h3>
        <div class="form-row">
          <label>名称</label>
          <input v-model="editing.skillName" />
        </div>
        <div class="form-row">
          <label>描述</label>
          <input v-model="editing.description" />
        </div>
        <div class="form-row">
          <label>系统提示词</label>
          <textarea v-model="editing.systemPrompt" rows="6"></textarea>
        </div>
        <div class="form-row">
          <label>默认模型</label>
          <input v-model="editing.defaultModel" />
        </div>
        <div class="form-row">
          <label>最大工具调用次数</label>
          <input v-model.number="editing.maxToolCalls" type="number" />
        </div>
        <div class="form-row">
          <label>最大会话消息数</label>
          <input v-model.number="editing.maxSessionMessages" type="number" />
        </div>
        <div class="form-row">
          <label>工具定义 (JSON)</label>
          <textarea v-model="editing.toolDefinitions" rows="6" placeholder='[{"type":"function","function":{"name":"python_exec",...}}]'></textarea>
        </div>
        <div class="form-row">
          <label>工具配置 (JSON)</label>
          <textarea v-model="editing.toolConfig" rows="3"></textarea>
        </div>
        <div class="form-actions">
          <button class="btn-default" @click="showEditDialog = false">取消</button>
          <button class="btn-primary" @click="saveEdit">保存</button>
        </div>
      </div>
    </div>

    <!-- 创建对话框 -->
    <div v-if="showCreateDialog" class="modal-mask" @click.self="showCreateDialog = false">
      <div class="modal">
        <h3>新增技能</h3>
        <div class="form-row">
          <label>Code *</label>
          <input v-model="newSkill.skillCode" placeholder="唯一标识，如 my_skill" />
        </div>
        <div class="form-row">
          <label>名称 *</label>
          <input v-model="newSkill.skillName" />
        </div>
        <div class="form-row">
          <label>类型</label>
          <select v-model="newSkill.skillType">
            <option :value="1">工具调用</option>
            <option :value="2">Claude Code 编排</option>
            <option :value="3">纯文本问答</option>
          </select>
        </div>
        <div class="form-row">
          <label>描述</label>
          <input v-model="newSkill.description" />
        </div>
        <div class="form-row">
          <label>系统提示词</label>
          <textarea v-model="newSkill.systemPrompt" rows="4"></textarea>
        </div>
        <div class="form-row">
          <label>默认模型</label>
          <input v-model="newSkill.defaultModel" />
        </div>
        <div class="form-actions">
          <button class="btn-default" @click="showCreateDialog = false">取消</button>
          <button class="btn-primary" @click="submitCreate">创建</button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.claude-skill-page { padding: 20px; }
.page-header h2 { margin: 0 0 4px 0; font-size: 20px; }
.subtitle { color: #888; margin: 0 0 16px 0; font-size: 13px; }
.status-bar { background: #f7f7f9; padding: 10px 14px; margin-bottom: 14px; border-radius: 4px; display: flex; justify-content: space-between; flex-wrap: wrap; gap: 8px; }
.status-meta { font-size: 12px; color: #666; display: flex; gap: 16px; }
.ml-2 { margin-left: 8px; }
.toolbar { display: flex; gap: 8px; margin-bottom: 12px; }
.btn-primary { background: #409eff; color: #fff; border: 0; padding: 6px 14px; border-radius: 4px; cursor: pointer; }
.btn-default { background: #fff; color: #606266; border: 1px solid #dcdfe6; padding: 6px 14px; border-radius: 4px; cursor: pointer; }
.btn-link { background: none; border: 0; color: #409eff; cursor: pointer; padding: 0 4px; }
.btn-danger { color: #f56c6c; }
.loading { padding: 20px; text-align: center; color: #888; }
.skill-table { width: 100%; border-collapse: collapse; font-size: 13px; }
.skill-table th, .skill-table td { padding: 8px 10px; border-bottom: 1px solid #ebeef5; text-align: left; }
.skill-table th { background: #f5f7fa; font-weight: 600; color: #606266; }
.tag { display: inline-block; padding: 2px 8px; border-radius: 10px; font-size: 12px; }
.tag-on { background: #f0f9eb; color: #67c23a; }
.tag-off { background: #fef0f0; color: #f56c6c; }
code { background: #f0f0f0; padding: 1px 4px; border-radius: 3px; font-family: monospace; font-size: 12px; }
.modal-mask { position: fixed; inset: 0; background: rgba(0,0,0,0.4); display: flex; align-items: center; justify-content: center; z-index: 100; }
.modal { background: #fff; border-radius: 6px; padding: 20px; width: 600px; max-width: 90vw; max-height: 90vh; overflow-y: auto; }
.modal h3 { margin: 0 0 16px 0; }
.form-row { margin-bottom: 12px; }
.form-row label { display: block; margin-bottom: 4px; color: #606266; font-size: 13px; }
.form-row input, .form-row textarea, .form-row select { width: 100%; box-sizing: border-box; padding: 6px 8px; border: 1px solid #dcdfe6; border-radius: 3px; font-size: 13px; font-family: inherit; }
.form-actions { display: flex; gap: 8px; justify-content: flex-end; margin-top: 16px; }
</style>
