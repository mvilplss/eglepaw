import { get, del } from './http'
import type { PageResult } from './http'

export interface DeviceItem {
  id: number
  deviceId: string
  name: string | null
  country: string | null
  androidId: string | null
  osVersion: string | null
  model: string | null
  appVersion: string | null
  network: string | null
  latitude: number | null
  longitude: number | null
  online: boolean
  lastOnlineTime: string | null
  createTime: string | null
}

export function pageDevices(params: { page: number; pageSize: number; keyword?: string }) {
  return get<PageResult<DeviceItem>>('/admin/devices', params)
}

export function getDevice(id: number) {
  return get<DeviceItem>(`/admin/devices/${id}`)
}

export function deleteDevice(id: number) {
  return del<void>(`/admin/devices/${id}`)
}
