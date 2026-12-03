import { get, post } from './http'
import type { PageResult } from './http'

export interface WecomTaskItem {
  taskId: string
  deviceId: string
  opType: string
  receiver: string | null
  receiverType: string
  status: string
  error: string | null
  screenshot: string | null
  attempts: number
  dispatchTime: string | null
  finishTime: string | null
  createTime: string
}

export interface WecomMessageItem {
  id: number
  deviceId: string
  conversation: string
  direction: string
  sender: string | null
  content: string
  msgType: string
  sentAt: string | null
  timePrecision: string
  taskId: string | null
  source: string
  rid: number | null
  mediaUrl: string | null
  mediaMd5: string | null
  mediaSize: number | null
  mediaPath: string | null
  createTime: string
}

export interface WecomAccountItem {
  id: number
  deviceId: string
  accountName: string | null
  status: string
  lastSendTime: string | null
  offlineCount: number | null
}

export function submitMessage(body: { deviceId: string; receiver: string; receiverType: string; content: string }) {
  return post<{ taskId: string }>('/admin/wecom/messages', body)
}

export function pageTasks(params: { page: number; pageSize: number; deviceId?: string; status?: string; opType?: string }) {
  return get<PageResult<WecomTaskItem>>('/admin/wecom/tasks', params)
}

export function retryTask(taskId: string) {
  return post<void>(`/admin/wecom/tasks/${taskId}/retry`, {})
}

export function markTaskSent(taskId: string) {
  return post<void>(`/admin/wecom/tasks/${taskId}/mark-sent`, {})
}

export function triggerScan(deviceId: string) {
  return post<{ taskId: string }>('/admin/wecom/tasks/scan', { deviceId })
}

export function triggerRead(taskId: string) {
  return post<{ taskId: string }>(`/admin/wecom/tasks/${taskId}/read`, {})
}

export function pageInbox(params: { page: number; pageSize: number; deviceId?: string; conversation?: string; source?: string }) {
  return get<PageResult<WecomMessageItem>>('/admin/wecom/inbox', params)
}

export interface DbSyncResult {
  syncId: string
  queued: boolean
}

export function triggerDbSync(deviceId: string, full = false) {
  return post<DbSyncResult>(`/admin/wecom/devices/${deviceId}/db-sync`, { full })
}

export interface WecomContactItem {
  id: number
  deviceId: string
  profile: string
  unionid: string | null
  name: string | null
  avatar: string | null
  source: string
}

export function listContacts(deviceId: string) {
  return get<WecomContactItem[]>(`/admin/wecom/devices/${deviceId}/contacts`)
}

export function fetchMedia(deviceId: string, rid: number) {
  return post<{ queued: boolean; rid: number }>(`/admin/wecom/devices/${deviceId}/media`, { rid })
}

export function pageAccounts(params: { page: number; pageSize: number }) {
  return get<PageResult<WecomAccountItem>>('/admin/wecom/accounts', params)
}

export function upsertAccount(body: { deviceId: string; accountName?: string }) {
  return post<WecomAccountItem>('/admin/wecom/accounts', body)
}

export function accountAction(id: number, action: 'pause' | 'resume' | 'ban') {
  return post<void>(`/admin/wecom/accounts/${id}/${action}`, {})
}
