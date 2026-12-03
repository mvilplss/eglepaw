import { post } from './http'

export interface RpcResponse {
  id: string
  status: string
  result?: unknown
  error?: string
}

export function callRpc(deviceId: string, method: string, params?: Record<string, unknown>) {
  return post<RpcResponse>('/admin/devices/rpc', {
    deviceId,
    method,
    params: params && Object.keys(params).length > 0 ? params : undefined,
  })
}
