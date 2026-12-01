import type {
  AIProviders,
  AIUsageRecord,
  AnalysisRun,
  CodeSymbol,
  ImpactAnalysis,
  ImpactRequest,
  IndexStatus,
  Insight,
  InsightRequest,
  QuestionAnswer,
  QuestionRequest,
  SearchFacets,
  SearchParams,
  SearchResponse,
  SymbolPickerResponse,
  TargetSuggestions,
  ArchitectureReport,
  AnalyzeRepositoryResponse,
  ConsolidatedReport,
  CoverageReport,
  Dependency,
  Finding,
  FindingFilters,
  TestsReport,
  PageResponse,
  Repository,
  RepositoryStats,
  Snapshot,
} from '../types/api'
import { apiFetch } from './client'

export const analyzeRepository = (url: string, forceRescan: boolean) =>
  apiFetch<AnalyzeRepositoryResponse>('/api/v1/repositories/analyze', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ url, forceRescan }),
  })

/** Erases everything the platform stored for a repository (204). Nothing on GitHub is touched. */
export const deleteRepository = (repositoryId: string) =>
  apiFetch<void>(`/api/v1/repositories/${repositoryId}`, { method: 'DELETE' })

export const listRepositories = (page = 0, size = 20) =>
  apiFetch<PageResponse<Repository>>(`/api/v1/repositories?page=${page}&size=${size}`)

export const getRepositoryStats = () => apiFetch<RepositoryStats>('/api/v1/repositories/stats')

export const getRepository = (repositoryId: string) => apiFetch<Repository>(`/api/v1/repositories/${repositoryId}`)

export const listSnapshots = (repositoryId: string, page = 0, size = 50) =>
  apiFetch<PageResponse<Snapshot>>(`/api/v1/repositories/${repositoryId}/snapshots?page=${page}&size=${size}`)

export const getAnalysisRun = (runId: string) => apiFetch<AnalysisRun>(`/api/v1/analysis-runs/${runId}`)

export const cancelAnalysisRun = (runId: string) =>
  apiFetch<AnalysisRun>(`/api/v1/analysis-runs/${runId}/cancel`, { method: 'POST' })

export const getReport = (repositoryId: string, snapshotId: string) =>
  apiFetch<ConsolidatedReport>(`/api/v1/repositories/${repositoryId}/reports/${snapshotId}`)

export const getArchitecture = (repositoryId: string, snapshotId: string) =>
  apiFetch<ArchitectureReport>(`/api/v1/repositories/${repositoryId}/snapshots/${snapshotId}/architecture`)

function query(params: Record<string, string | number | boolean | undefined | null>): string {
  const search = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && value !== '') {
      search.set(key, String(value))
    }
  }
  const text = search.toString()
  return text ? `?${text}` : ''
}

const snapshotBase = (repositoryId: string, snapshotId: string) =>
  `/api/v1/repositories/${repositoryId}/snapshots/${snapshotId}`

export const getFindings = (repositoryId: string, snapshotId: string, filters: FindingFilters) =>
  apiFetch<PageResponse<Finding>>(`${snapshotBase(repositoryId, snapshotId)}/findings${query({ ...filters })}`)

/** The filters of a SARIF export (download or email); an export is never paged. */
function exportFilters(filters: FindingFilters): FindingFilters {
  const rest: FindingFilters = { ...filters }
  delete rest.page
  delete rest.size
  return rest
}

/** Address of the SARIF download for the current filters; a plain link, so the browser saves the file. */
export const findingsExportUrl = (repositoryId: string, snapshotId: string, filters: FindingFilters) =>
  `${snapshotBase(repositoryId, snapshotId)}/findings/export${query({ format: 'sarif', ...exportFilters(filters) })}`

/** `GET /api/v1/features`: optional features the server has switched on. */
export interface Features {
  sarifEmail: { enabled: boolean; maxRecipients: number }
}

export const getFeatures = () => apiFetch<Features>('/api/v1/features')

export interface SarifEmailResult {
  recipients: string[]
  findingCount: number
  fileName: string
  messageId: string | null
}

/** Emails the SARIF export (same filters as the download) as an attachment. Recipients must be approved by the server. */
export const emailFindingsSarif = (
  repositoryId: string,
  snapshotId: string,
  filters: FindingFilters,
  request: { to: string[]; note?: string },
) =>
  apiFetch<SarifEmailResult>(`${snapshotBase(repositoryId, snapshotId)}/findings/export/email${query({ ...exportFilters(filters) })}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  })

export const getDependencies = (
  repositoryId: string,
  snapshotId: string,
  filters: { ecosystem?: string; module?: string; scope?: string; vulnerable?: boolean; page?: number; size?: number },
) => apiFetch<PageResponse<Dependency>>(`${snapshotBase(repositoryId, snapshotId)}/dependencies${query({ ...filters })}`)

export const getTests = (repositoryId: string, snapshotId: string) =>
  apiFetch<TestsReport>(`${snapshotBase(repositoryId, snapshotId)}/tests`)

export const getCoverage = (repositoryId: string, snapshotId: string) =>
  apiFetch<CoverageReport>(`${snapshotBase(repositoryId, snapshotId)}/coverage`)

// ── MVP 3: symbols and AI insights ──────────────────────────────────────────────────────────

export const getSymbol = (repositoryId: string, snapshotId: string, symbolId: string) =>
  apiFetch<CodeSymbol>(`${snapshotBase(repositoryId, snapshotId)}/symbols/${symbolId}`)

export const requestInsight = (repositoryId: string, snapshotId: string, request: InsightRequest) =>
  apiFetch<Insight>(`${snapshotBase(repositoryId, snapshotId)}/insights`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  })

export const getAIProviders = () => apiFetch<AIProviders>('/api/v1/ai/providers')

export const getAIUsage = (filters: { provider?: string; feature?: string; page?: number; size?: number }) =>
  apiFetch<PageResponse<AIUsageRecord>>(`/api/v1/ai/usage${query({ ...filters })}`)

// ── MVP 4: search index, search and Q&A ────────────────────────────────────────────────────────

export const getIndexStatus = (repositoryId: string, snapshotId: string) =>
  apiFetch<IndexStatus>(`${snapshotBase(repositoryId, snapshotId)}/index`)

export const requestIndex = (repositoryId: string, snapshotId: string) =>
  apiFetch<IndexStatus>(`${snapshotBase(repositoryId, snapshotId)}/index`, { method: 'POST' })

export const searchSnapshot = (repositoryId: string, snapshotId: string, params: SearchParams) =>
  apiFetch<SearchResponse>(`${snapshotBase(repositoryId, snapshotId)}/search${query({ ...params })}`)

export const getSearchFacets = (repositoryId: string, snapshotId: string) =>
  apiFetch<SearchFacets>(`${snapshotBase(repositoryId, snapshotId)}/search/facets`)

export const askQuestion = (repositoryId: string, snapshotId: string, request: QuestionRequest) =>
  apiFetch<QuestionAnswer>(`${snapshotBase(repositoryId, snapshotId)}/questions`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  })

// ── MVP 5: impact analysis ─────────────────────────────────────────────────────────────────────

export const getImpactSymbols = (repositoryId: string, snapshotId: string, q: string) =>
  apiFetch<SymbolPickerResponse>(`${snapshotBase(repositoryId, snapshotId)}/impact-analysis/symbols${query({ q })}`)

export const analyzeImpact = (repositoryId: string, snapshotId: string, request: ImpactRequest) =>
  apiFetch<ImpactAnalysis>(`${snapshotBase(repositoryId, snapshotId)}/impact-analysis`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  })

export const suggestImpactTargets = (repositoryId: string, snapshotId: string, changeDescription: string) =>
  apiFetch<TargetSuggestions>(`${snapshotBase(repositoryId, snapshotId)}/impact-analysis/suggestions`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ changeDescription }),
  })
