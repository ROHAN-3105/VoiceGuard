export const auditModes = ['STANDARD', 'HYBRID'] as const
export const auditStatuses = ['PASS', 'VIOLATION', 'REVIEW_REQUIRED', 'ERROR'] as const
export const severities = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'NONE'] as const
export const reviewStatuses = ['OPEN', 'IN_REVIEW', 'RESOLVED'] as const
export const reviewResolutions = ['CONFIRMED_VIOLATION', 'NO_VIOLATION', 'INCONCLUSIVE'] as const

export type AuditMode = typeof auditModes[number]
export type AuditStatus = typeof auditStatuses[number]
export type Severity = typeof severities[number]
export type ReviewStatus = typeof reviewStatuses[number]
export type ReviewResolution = typeof reviewResolutions[number]
export type Speaker = 'AGENT' | 'CUSTOMER'
export type SemanticStatus = 'DISABLED' | 'NOT_SELECTED' | 'COMPLETED' | 'TIMEOUT' | 'UNAVAILABLE'
  | 'INVALID_RESPONSE' | 'INPUT_LIMIT_EXCEEDED' | 'OVERLOADED' | 'INTERRUPTED' | 'PIPELINE_ERROR'
export type Certainty = 'CONFIRMED' | 'UNCERTAIN'

export interface Turn {
  speaker: Speaker
  text: string
}

export interface CallTranscript {
  callId: string
  agentId: string
  timestamp: string
  transcript: Turn[]
}

export interface CallDetail {
  createdAt: string
  call: CallTranscript
}

export interface Violation {
  policyId: string
  policyVersion: string
  category: string
  severity: Severity
  turnIndex: number
  speaker: Speaker
  startOffset: number
  endOffset: number
  evidence: string
  explanation: string
  detectorSource: string
  certainty: Certainty
  recommendedAction: string
}

export interface SemanticTiming {
  wallNanos: number
  loadNanos: number | null
  ollamaTotalNanos: number | null
  attempts: number
}

export interface AuditResult {
  callId: string
  agentId: string
  policyRevision: string
  status: AuditStatus
  severity: Severity
  findings: Violation[]
  error: string | null
  auditMode: AuditMode
  semanticStatus: SemanticStatus
  semanticTiming: SemanticTiming | null
}

export interface AuditSummary {
  auditId: number
  callId: string
  agentId: string
  status: AuditStatus
  severity: Severity
  auditMode: AuditMode
  semanticStatus: SemanticStatus
  policyRevision: string
  createdAt: string
}

export interface AuditDetail {
  auditId: number
  createdAt: string
  audit: AuditResult
}

export interface Finding {
  findingId: number
  audit: AuditSummary
  finding: Violation
}

export interface CountByPolicy {
  policyId: string
  findings: number
  audits: number
}

export interface DashboardSummary {
  calls: number
  audits: number
  auditStatuses: Record<AuditStatus, number>
  findings: number
  openReviews: number
  recentAudits: AuditSummary[]
}

export interface Trend {
  date: string
  audits: number
  auditStatuses: Record<AuditStatus, number>
}

export interface Page<T> {
  page: number
  size: number
  totalElements: number
  items: T[]
}

export interface PageQuery {
  page?: number
  size?: number
  sort?: 'NEWEST' | 'OLDEST'
}

export interface AuditFilters extends PageQuery {
  q?: string
  callId?: string
  agentId?: string
  status?: AuditStatus | ''
  severity?: Severity | ''
  policyId?: string
  mode?: AuditMode | ''
  from?: string
  to?: string
}

export interface SemanticAvailability {
  enabled: boolean
  ollamaAvailable: boolean
  configuredModel: string
  modelAvailable: boolean
  modelDigest: string | null
  routingStrategy: 'ALL_CALLS' | 'SELECTIVE'
}

export type BatchStatus = 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'COMPLETED_WITH_ERRORS' | 'FAILED'

export interface BatchSummary {
  batchId: string
  status: BatchStatus
  totalSubmittedCalls: number
  acceptedCalls: number
  rejectedCalls: number
  completedCalls: number
  failedCalls: number
  passedCalls: number
  violationCount: number
  reviewRequiredCount: number
  progressPercentage: number
  durationMillis: number
  auditMode: AuditMode
  semanticIncompleteCount: number
}

export interface BatchItem {
  index: number
  callId: string | null
  status: 'COMPLETED' | 'REJECTED' | 'FAILED'
  audit: AuditResult | null
  error: string | null
  auditId: number | null
}

export interface BatchPage extends Page<BatchItem> {
  batchId: string
}

export interface Policy {
  id: string
  name: string
  description: string
  version: string
  severity: Severity
  rule: string
  detectorType: string
  enabled: boolean
  recommendedAction: string
}

export interface PolicyCatalog {
  policyRevision: string
  policies: Policy[]
}

export interface ReviewSummary {
  reviewId: number
  status: ReviewStatus
  resolution: ReviewResolution | null
  version: number
  createdAt: string
  updatedAt: string
  audit: AuditSummary
}

export interface ReviewEntry {
  id: number
  status: ReviewStatus
  resolution: ReviewResolution | null
  reviewer: string
  note: string
  createdAt: string
}

export interface ReviewDetail {
  review: ReviewSummary
  machineAudit: AuditResult
  history: Page<ReviewEntry>
}

export interface ReviewUpdate {
  version: number
  status: ReviewStatus
  resolution: ReviewResolution | null
  reviewer: string
  note: string
}
