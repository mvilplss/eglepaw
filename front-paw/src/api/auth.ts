import { post } from './http'

export interface LoginResponse {
  token: string
  username: string
  nickname: string
}

export function login(username: string, password: string) {
  return post<LoginResponse>('/admin/auth/login', { username, password })
}

export function logout() {
  return post<void>('/admin/auth/logout')
}
