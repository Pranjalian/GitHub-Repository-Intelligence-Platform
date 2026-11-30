import type { AuditPage, Investigation, InvestigationSummary, InvestigationType, InvestigationTypeId } from '../types/api'
import { apiFetch } from './client'

const snapshotBase = (repositoryId: string, snapshotId: string) => `/api/v1/repositories/${repositoryId}/snapshots/${snapshotId}`

export const getInvestigationTypes = () => apiFetch<InvestigationType[]>('/api/v1/investigations/types')

export const listInvestigations = (repositoryId: string, snapshotId: string) =>
  apiFetch<InvestigationSummary[]>(`${snapshotBase(repositoryId, snapshotId)}/investigations`)

export const startInvestigation = (repositoryId: string, snapshotId: string, type: InvestigationTypeId, provider?: string | null) =>
  apiFetch<InvestigationSummary>(`${snapshotBase(repositoryId, snapshotId)}/investigations`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ type, provider: provider ?? null }),
  })

export const getInvestigation = (id: string) => apiFetch<Investigation>(`/api/v1/investigations/${id}`)

export const cancelInvestigation = (id: string) =>
  apiFetch<InvestigationSummary>(`/api/v1/investigations/${id}/cancel`, { method: 'POST' })

export interface AuditFilters {
  role?: string
  engine?: string
  q?: string
  page?: number
  size?: number
}

export const getAuditPage = (id: string, filters: AuditFilters) => {
  const params = new URLSearchParams()
  Object.entries(filters).forEach(([key, value]) => {
    if (value !== undefined && value !== '') params.set(key, String(value))
  })
  const qs = params.toString()
  return apiFetch<AuditPage>(`/api/v1/investigations/${id}/steps${qs ? `?${qs}` : ''}`)
}

/** The full audit export (all steps, nothing paged) as the server sends it. */
export const auditExportUrl = (id: string, format: 'json' | 'csv') => `/api/v1/investigations/${id}/audit?format=${format}`
