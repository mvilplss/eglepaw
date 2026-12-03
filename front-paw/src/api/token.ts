import { get, post, put, del } from './http'
import type { PageResult } from './http'

export interface TokenItem {
  id: number
  name: string | null
  token: string
  status: number
  lastOnlineTime: string | null
  createTime: string | null
  onlineDeviceId: string | null
  onlineDeviceName: string | null
}

export interface TokenCreated {
  id: number
  name: string | null
  token: string
}

export function pageTokens(params: { page: number; pageSize: number; status?: number }) {
  return get<PageResult<TokenItem>>('/admin/tokens', params)
}

export function createToken(name?: string) {
  return post<TokenCreated>('/admin/tokens', { name: name || null })
}

export function updateTokenStatus(id: number, status: number) {
  return put<void>(`/admin/tokens/${id}/status`, { status })
}

export function deleteToken(id: number) {
  return del<void>(`/admin/tokens/${id}`)
}
