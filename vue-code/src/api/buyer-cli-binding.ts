import request from '@/utils/request'

export function listBindings(data: { accountId?: number; xyGoodsId?: string }) {
  return request({
    url: '/buyer-cli-binding/list',
    method: 'post',
    data
  })
}

export function addBinding(data: {
  accountId: number
  xyGoodsId: string
  buyerUserId: string
  buyerUserName?: string
  note?: string
}) {
  return request({
    url: '/buyer-cli-binding/add',
    method: 'post',
    data
  })
}

export function toggleBinding(data: {
  accountId: number
  xyGoodsId: string
  buyerUserId: string
  enabled: number
}) {
  return request({
    url: '/buyer-cli-binding/toggle',
    method: 'post',
    data
  })
}

export function deleteBinding(data: {
  accountId: number
  xyGoodsId: string
  buyerUserId: string
}) {
  return request({
    url: '/buyer-cli-binding/delete',
    method: 'post',
    data
  })
}

export interface BuyerCandidate {
  xyGoodsId: string
  buyerUserId: string
  buyerUserName: string
  lastMessageTime: number
  messageCount: number
}

/**
 * 从历史聊天里聚合候选买家（按 accountId + xyGoodsId 过滤）
 * 自动排除已绑定的（启用 + 禁用都排除）
 */
export function listCandidates(data: { accountId: number; xyGoodsId: string }) {
  return request<BuyerCandidate[]>({
    url: '/buyer-cli-binding/candidates',
    method: 'post',
    data
  })
}