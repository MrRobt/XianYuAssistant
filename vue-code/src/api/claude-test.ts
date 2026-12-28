import request from '@/utils/request'

export interface ClaudeTestResult {
  ok: boolean
  httpStatus?: number
  latencyMs?: number
  model?: string
  replySnippet?: string
  error?: string
}

/**
 * 测试 Claude API 连通性（复用 sys_setting 中 anthropic_* 配置）
 * 不写 session 表；最小请求 messages=[{role:user, content:"ping"}] + max_tokens=16
 */
export function testClaudeApi() {
  return request<ClaudeTestResult>({
    url: '/claude-api/test',
    method: 'post',
    data: {}
  })
}