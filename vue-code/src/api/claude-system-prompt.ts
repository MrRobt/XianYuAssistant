import request from '@/utils/request'

export function getClaudeDefaultPrompt() {
  return request({
    url: '/claude-system-prompt/get',
    method: 'post',
    data: {}
  })
}

export function saveClaudeDefaultPrompt(data: { prompt: string }) {
  return request({
    url: '/claude-system-prompt/save',
    method: 'post',
    data
  })
}