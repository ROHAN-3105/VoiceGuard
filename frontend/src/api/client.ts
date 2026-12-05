import type {
  AuditDetail, AuditFilters, AuditMode, AuditResult, AuditSummary, BatchPage, BatchSummary,
  CallDetail, CallTranscript, CountByPolicy, DashboardSummary, Finding, Page, PageQuery,
  PolicyCatalog, ReviewDetail, ReviewEntry, ReviewStatus, ReviewSummary, ReviewUpdate,
  SemanticAvailability, Trend,
} from '../types/api'
import type { AccuracyReport, BenchmarkReport } from '../types/reports'

const apiBase = import.meta.env.VITE_API_URL?.trim().replace(/\/+$/, '') || '/api'

const statusMessage: Record<number, string> = {
  400: 'The request is invalid. Check the values and try again.',
  404: 'This record or endpoint is unavailable.',
  409: 'This request conflicts with a saved record. Check the latest details and try again.',
  413: 'The file exceeds the server upload limit.',
  415: 'Use a JSON or CSV transcript file.',
  429: 'Audit capacity is full. Wait a moment before retrying.',
  500: 'The backend could not complete this operation.',
  502: 'The application could not reach the backend.',
  503: 'The backend or its database is temporarily unavailable.',
}

export class ApiError extends Error {
  readonly status: number
  readonly advice: string
  readonly issues: string[]

  constructor(status: number, body: unknown) {
    const details = body && typeof body === 'object'
      ? body as { code?: string; message?: string; issues?: { field?: string; message?: string }[] }
      : {}
    const advice = statusMessage[status] ?? (status === 0 ? 'The backend could not be reached.' : 'The request failed.')
    super(details.code === 'REPORT_UNAVAILABLE' ? 'No measurement report is available yet.' : advice)
    this.name = 'ApiError'
    this.status = status
    this.advice = advice
    this.issues = Array.isArray(details.issues)
      ? details.issues.flatMap(issue => typeof issue.message === 'string' ? [issue.message] : [])
      : typeof details.message === 'string' && details.message ? [details.message] : []
  }
}

const query = (filters: object) => {
  const values = new URLSearchParams()
  for (const [key, value] of Object.entries(filters)) {
    if (typeof value === 'number' || typeof value === 'string' && value !== '') {
      values.set(key, String(value))
    }
  }
  return values.size ? '?' + values : ''
}

async function request<T>(path: string, init?: RequestInit, allowAuditError = false) {
  const headers = new Headers(init?.headers)
  headers.set('Accept', 'application/json')
  if (typeof init?.body === 'string') headers.set('Content-Type', 'application/json')
  let response: Response
  try {
    response = await fetch(apiBase + path, { ...init, headers })
  } catch (error) {
    if (init?.signal?.aborted) throw error
    throw new ApiError(0, null)
  }
  const body: unknown = response.headers.get('content-type')?.includes('json')
    ? await response.json().catch(() => null)
    : null
  const isMachineError = allowAuditError && response.status === 500 && body !== null
    && typeof body === 'object' && 'status' in body && body.status === 'ERROR'
    && 'auditMode' in body && 'findings' in body
  if ((!response.ok && !isMachineError) || body === null) {
    throw new ApiError(response.ok ? 502 : response.status, body)
  }
  return { data: body as T, headers: response.headers }
}

async function get<T>(path: string, signal?: AbortSignal) {
  return (await request<T>(path, { signal })).data
}

export const api = {
  health: (signal?: AbortSignal) => get<{ status: string }>('/health', signal),
  semantic: (signal?: AbortSignal) => get<SemanticAvailability>('/semantic/status', signal),
  policies: (signal?: AbortSignal) => get<PolicyCatalog>('/policies', signal),
  dashboard: (signal?: AbortSignal) => get<DashboardSummary>('/dashboard/summary', signal),
  trends: (from: string, to: string, signal?: AbortSignal) =>
    get<Trend[]>('/dashboard/trends' + query({ from, to }), signal),
  policyCounts: (signal?: AbortSignal) => get<CountByPolicy[]>('/dashboard/policies', signal),
  call: (id: string, signal?: AbortSignal) => get<CallDetail>('/calls/by-id' + query({ callId: id }), signal),
  audits: (filters: AuditFilters, signal?: AbortSignal) => get<Page<AuditSummary>>('/audits' + query(filters), signal),
  audit: (id: string | number, signal?: AbortSignal) => get<AuditDetail>('/audits/' + encodeURIComponent(id), signal),
  violations: (filters: AuditFilters, signal?: AbortSignal) => get<Page<Finding>>('/violations' + query(filters), signal),
  reviews: (filters: AuditFilters & { reviewStatus?: ReviewStatus | '' }, signal?: AbortSignal) =>
    get<Page<ReviewSummary>>('/reviews' + query(filters), signal),
  review: (id: string | number, signal?: AbortSignal) => get<ReviewDetail>('/reviews/' + encodeURIComponent(id), signal),
  reviewHistory: (id: string, paging: PageQuery, signal?: AbortSignal) =>
    get<Page<ReviewEntry>>('/reviews/' + encodeURIComponent(id) + '/history' + query(paging), signal),
  updateReview: async (id: string, update: ReviewUpdate, signal?: AbortSignal) =>
    (await request<ReviewSummary>('/reviews/' + encodeURIComponent(id), {
      method: 'PATCH', body: JSON.stringify(update), signal,
    })).data,
  auditCall: async (call: CallTranscript, mode: AuditMode, signal?: AbortSignal) => {
    const result = await request<AuditResult>('/audit/call' + query({ mode }),
      { method: 'POST', body: JSON.stringify(call), signal }, true)
    return { audit: result.data, auditId: result.headers.get('X-Audit-Id') }
  },
  upload: async (file: File, mode: AuditMode, idempotencyKey: string, signal?: AbortSignal) => {
    const body = new FormData()
    body.set('file', file)
    return (await request<BatchSummary>('/audit/upload' + query({ mode }),
      { method: 'POST', headers: { 'Idempotency-Key': idempotencyKey }, body, signal })).data
  },
  batch: (id: string, signal?: AbortSignal) =>
    get<BatchSummary>('/audit/batch/' + encodeURIComponent(id), signal),
  batchItems: (id: string, page: number, size: number, signal?: AbortSignal) =>
    get<BatchPage>('/audit/batch/' + encodeURIComponent(id) + '/results' + query({ page, size }), signal),
  benchmarks: (signal?: AbortSignal) =>
    get<{ reportId: string; report: BenchmarkReport }[]>('/benchmarks', signal),
  evaluation: (signal?: AbortSignal) => get<AccuracyReport>('/evaluation/latest', signal),
}
