import { apiFetch } from './client'

/** `GET /api/v1/auth/session` and the `POST /login` body. `username` is only present when signed in. */
export interface SessionState {
  authRequired: boolean
  authenticated: boolean
  username?: string
  /** Only reported to signed-out callers: the server has an invite code set, so /signup works. */
  registrationOpen?: boolean
}

export const getSession = () => apiFetch<SessionState>('/api/v1/auth/session')

export const login = (username: string, password: string) =>
  apiFetch<SessionState>('/api/v1/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password }),
  })

export const register = (username: string, password: string, inviteCode: string) =>
  apiFetch<SessionState>('/api/v1/auth/register', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password, inviteCode }),
  })

export const logout = () => apiFetch<void>('/api/v1/auth/logout', { method: 'POST' })
