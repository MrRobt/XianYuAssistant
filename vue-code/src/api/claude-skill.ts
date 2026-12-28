import { request } from '@/utils/request'
import type { ApiResponse } from '@/types'

// === Claude 技能类型定义 ===

export interface ClaudeSkill {
  id: number
  skillCode: string
  skillName: string
  skillType: number          // 1=TOOL_CALL, 2=CLAUDE_CODE, 3=PLAIN_TEXT
  description: string
  systemPrompt: string
  toolDefinitions: string | null
  toolConfig: string | null
  defaultModel: string
  maxToolCalls: number
  maxSessionMessages: number
  enabled: number            // 0/1
  isBuiltin: number          // 0/1
  sortOrder: number
  createTime: string
  updateTime: string
}

export interface ClaudeSkillBinding {
  id: number
  xianyuAccountId: number
  xyGoodsId: string
  skillId: number
  priority: number
  enabled: number
  extraConfig: string | null
  createTime: string
}

export interface ClaudeSkillBindingWithSkill extends ClaudeSkillBinding {
  skill: ClaudeSkill | null
}

export interface ClaudeStatus {
  enabled: boolean
  available: boolean
  apiKeyConfigured: boolean
  baseUrlConfigured: boolean
  message: string
  baseUrl: string | null
  model: string
}

// === API 方法 ===

export function listSkills() {
  return request<ApiResponse<ClaudeSkill[]>>({ url: '/claude-skill/list', method: 'POST', data: {} })
}

export function listEnabledSkills() {
  return request<ApiResponse<ClaudeSkill[]>>({ url: '/claude-skill/listEnabled', method: 'POST', data: {} })
}

export function getSkill(id: number) {
  return request<ApiResponse<ClaudeSkill>>({ url: '/claude-skill/get', method: 'POST', data: { id } })
}

export function getSkillByCode(skillCode: string) {
  return request<ApiResponse<ClaudeSkill>>({ url: '/claude-skill/getByCode', method: 'POST', data: { skillCode } })
}

export function createSkill(skill: Partial<ClaudeSkill>) {
  return request<ApiResponse<ClaudeSkill>>({ url: '/claude-skill/create', method: 'POST', data: skill })
}

export function updateSkill(skill: Partial<ClaudeSkill>) {
  return request<ApiResponse<any>>({ url: '/claude-skill/update', method: 'POST', data: skill })
}

export function toggleSkill(id: number, enabled: number) {
  return request<ApiResponse<any>>({ url: '/claude-skill/toggle', method: 'POST', data: { id, enabled } })
}

export function deleteSkill(id: number) {
  return request<ApiResponse<any>>({ url: '/claude-skill/delete', method: 'POST', data: { id } })
}

export function getClaudeStatus() {
  return request<ApiResponse<ClaudeStatus>>({ url: '/claude-skill/status', method: 'POST', data: {} })
}

// === 绑定 API ===

export function listBindings(accountId: number, xyGoodsId: string) {
  return request<ApiResponse<ClaudeSkillBinding[]>>({
    url: '/claude-skill-binding/list', method: 'POST',
    data: { accountId, xyGoodsId }
  })
}

export function listBindingsWithSkill(accountId: number, xyGoodsId: string) {
  return request<ApiResponse<ClaudeSkillBindingWithSkill[]>>({
    url: '/claude-skill-binding/listWithSkill', method: 'POST',
    data: { accountId, xyGoodsId }
  })
}

export function bindSkills(accountId: number, xyGoodsId: string, items: Array<{
  skillId: number
  priority: number
  enabled: number
  extraConfig?: string
}>) {
  return request<ApiResponse<any>>({
    url: '/claude-skill-binding/bind', method: 'POST',
    data: { accountId, xyGoodsId, items }
  })
}

export function toggleBinding(id: number, enabled: number) {
  return request<ApiResponse<any>>({ url: '/claude-skill-binding/toggle', method: 'POST', data: { id, enabled } })
}

export function deleteBinding(id: number) {
  return request<ApiResponse<any>>({ url: '/claude-skill-binding/delete', method: 'POST', data: { id } })
}

// === 测试 API（SSE 流式） ===

export function streamTestSkill(skillId: number, msg: string, onChunk: (chunk: string) => void, onDone: () => void, onError: (err: any) => void) {
  // 使用 axios 的 stream 模式（fetch 流式）
  fetch('/claude-skill-test/stream', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ skillId, msg }),
    credentials: 'include'
  }).then(async (response) => {
    if (!response.ok || !response.body) {
      onError(new Error(`HTTP ${response.status}`))
      onDone()
      return
    }
    const reader = response.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let buffer = ''
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      // SSE 消息按 \n\n 分隔
      const parts = buffer.split('\n\n')
      buffer = parts.pop() || ''
      for (const part of parts) {
        const line = part.replace(/^data:\s*/, '').trim()
        if (line) onChunk(line)
      }
    }
    onDone()
  }).catch((err) => {
    onError(err)
    onDone()
  })
}
