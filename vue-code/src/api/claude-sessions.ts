import request from '@/utils/request'

export interface ClaudeSessionItem {
  id: number
  sessionKey: string
  xianyuAccountId: number
  xyGoodsId: string
  buyerUserId: string
  skillId?: number
  skillCode?: string
  messageCount?: number
  tokenEstimate?: number
  lastActiveAt?: string
  createdAt?: string
}

export interface ClaudeSessionMessage {
  id: number
  sessionId: number
  role: 'user' | 'assistant' | 'system' | 'tool'
  content: string
  toolCallId?: string
  toolName?: string
  tokenEstimate?: number
  createdAt?: string
}

export function listSessions(data: {
  pageNum?: number
  pageSize?: number
  accountId?: number
  xyGoodsId?: string
  buyerUserId?: string
}) {
  return request({
    url: '/claude-sessions/list',
    method: 'post',
    data
  })
}

export function getSessionMessages(data: { sessionId: number }) {
  return request({
    url: '/claude-sessions/messages',
    method: 'post',
    data
  })
}