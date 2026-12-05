import { AlertCircle, ArrowLeft, ArrowRight, Inbox, LoaderCircle } from 'lucide-react'
import type { ReactNode } from 'react'
import { ApiError } from '../api/client'
import { number, readable } from '../utils/format'

const badges: Record<string, [string, string]> = {
  PASS: ['green', 'Pass'], VIOLATION: ['red', 'Violation'], REVIEW_REQUIRED: ['amber', 'Review required'],
  ERROR: ['red', 'Error'], FAILED: ['red', 'Failed'], CRITICAL: ['red', 'Critical'], HIGH: ['amber', 'High'],
  MEDIUM: ['amber', 'Medium'], LOW: ['blue', 'Low'], STANDARD: ['slate', 'Standard'], HYBRID: ['violet', 'Hybrid'],
  COMPLETED: ['green', 'Completed'], COMPLETED_WITH_ERRORS: ['amber', 'Completed with errors'],
  TIMEOUT: ['amber', 'Timed out'], INVALID_RESPONSE: ['red', 'Invalid response'], UNAVAILABLE: ['amber', 'Unavailable'],
  INPUT_LIMIT_EXCEEDED: ['amber', 'Input limit exceeded'], OVERLOADED: ['amber', 'Overloaded'],
  CONFIRMED: ['red', 'Confirmed'], UNCERTAIN: ['amber', 'Uncertain'], OPEN: ['amber', 'Open'],
  IN_REVIEW: ['blue', 'In review'], RESOLVED: ['green', 'Resolved'], REJECTED: ['amber', 'Rejected'],
  RUNNING: ['blue', 'Running'], QUEUED: ['blue', 'Queued'],
}

export function Badge({ value }: { value: string }) {
  const [tone, label] = badges[value] ?? ['slate', readable(value)]
  return <span className={'badge badge-' + tone}>{label}</span>
}

export function Heading({ title, description, action }: { title: string; description?: string; action?: ReactNode }) {
  return <div className="page-heading">
    <div><h1>{title}</h1>{description && <p>{description}</p>}</div>
    {action && <div className="page-action">{action}</div>}
  </div>
}

export function Card({ children, className = '' }: { children: ReactNode; className?: string }) {
  return <section className={'card ' + className}>{children}</section>
}

export function CardHeading({ title, description, action }: { title: string; description?: string; action?: ReactNode }) {
  return <div className="card-heading">
    <div><h2>{title}</h2>{description && <p>{description}</p>}</div>{action}
  </div>
}

export function Loading({ label = 'Loading…' }: { label?: string }) {
  return <div className="loading-state" role="status"><LoaderCircle size={18} className="animate-spin" />{label}</div>
}

export function ErrorNotice({ error, retry }: { error: unknown; retry?: () => void }) {
  const message = error instanceof Error ? error.message : 'Something went wrong.'
  const issues = error instanceof ApiError ? error.issues : []
  return <div className="error-notice" role="alert">
    <AlertCircle size={19} aria-hidden="true" />
    <div><strong>{message}</strong>
      {issues.length > 0 && <ul>{issues.map((issue, index) => <li key={index}>{issue}</li>)}</ul>}
    </div>
    {retry && <button className="button button-quiet" type="button" onClick={retry}>Retry</button>}
  </div>
}

export function EmptyState({ title, description, action }: { title: string; description?: string; action?: ReactNode }) {
  return <div className="empty-state">
    <span className="empty-icon"><Inbox size={22} aria-hidden="true" /></span>
    <strong>{title}</strong>
    {description && <p>{description}</p>}
    {action}
  </div>
}

export function Pagination({ page, size, total, noun = 'results', onChange }: {
  page: number; size: number; total: number; noun?: string; onChange: (page: number) => void
}) {
  const first = total && page * size < total ? page * size + 1 : 0
  const last = first ? Math.min((page + 1) * size, total) : 0
  return <nav className="pagination" aria-label={noun + ' pagination'}>
    <span>{first ? number(first) + '–' + number(last) + ' of ' + number(total) : number(total)} {noun}</span>
    <div className="flex gap-2">
      <button type="button" className="button button-secondary" aria-label="Previous page"
        disabled={page === 0} onClick={() => onChange(page - 1)}><ArrowLeft size={15} /> Previous</button>
      <button type="button" className="button button-secondary" aria-label="Next page"
        disabled={(page + 1) * size >= total} onClick={() => onChange(page + 1)}>Next <ArrowRight size={15} /></button>
    </div>
  </nav>
}
