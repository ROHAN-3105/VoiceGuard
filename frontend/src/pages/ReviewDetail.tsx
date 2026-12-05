import { useCallback, useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { ArrowLeft, Check, Save } from 'lucide-react'
import { Link, useParams } from 'react-router-dom'
import { api, ApiError } from '../api/client'
import { AuditResultView, Transcript } from '../components/AuditResultView'
import { Badge, Card, CardHeading, EmptyState, ErrorNotice, Heading, Loading, Pagination } from '../components/ui'
import { useResource } from '../hooks/useResource'
import { reviewResolutions, reviewStatuses } from '../types/api'
import type { Page, ReviewEntry, ReviewResolution, ReviewStatus, ReviewSummary } from '../types/api'
import { date, readable } from '../utils/format'

function ReviewForm({ review, onSaved, onReload }: { review: ReviewSummary; onSaved: () => void; onReload: () => void }) {
  const [status, setStatus] = useState<ReviewStatus>(review.status)
  const [resolution, setResolution] = useState<ReviewResolution | ''>(review.resolution ?? '')
  const [name, setName] = useState('')
  const [note, setNote] = useState('')
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const controller = useRef<AbortController | null>(null)
  useEffect(() => () => controller.current?.abort(), [])
  const locked = review.status === 'RESOLVED'

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (saving) return
    if (!name.trim() || !note.trim() || status === 'RESOLVED' && !resolution) {
      setError(new Error('Enter a reviewer name and note, and select a resolution when closing a case.'))
      return
    }
    const request = new AbortController()
    controller.current = request
    setSaving(true)
    setError(null)
    try {
      await api.updateReview(String(review.reviewId), {
        version: review.version, status, resolution: status === 'RESOLVED' && resolution ? resolution : null,
        reviewer: name.trim(), note: note.trim(),
      }, request.signal)
      if (!request.signal.aborted) onSaved()
    } catch (requestError) {
      if (!request.signal.aborted) setError(requestError)
    } finally {
      if (!request.signal.aborted) setSaving(false)
    }
  }

  return <Card>
    <CardHeading title="Human review" action={<Badge value={review.status} />} />
    {locked && <p className="inform-note">Resolved as {readable(review.resolution ?? 'RESOLVED')}. You can add a follow-up note.</p>}
    <form onSubmit={submit} noValidate>
      <fieldset disabled={saving} className="form-stack">
        <label className="field">Reviewer name<input maxLength={128} required value={name}
          onChange={event => setName(event.target.value)} /></label>
        {!locked && <label className="field">Review status<select value={status} onChange={event => setStatus(event.target.value as ReviewStatus)}>
          {reviewStatuses.map(value => <option key={value} value={value}>{readable(value)}</option>)}
        </select></label>}
        {!locked && status === 'RESOLVED' && <label className="field">Resolution<select required value={resolution}
          onChange={event => setResolution(event.target.value as ReviewResolution)}>
          <option value="">Select a resolution</option>
          {reviewResolutions.map(value => <option key={value} value={value}>{readable(value)}</option>)}
        </select></label>}
        <label className="field">Review note<textarea maxLength={2000} required rows={5} value={note}
          onChange={event => setNote(event.target.value)} /></label>
        {error !== null && <ErrorNotice error={error} />}
        {error instanceof ApiError && error.status === 409 && <button className="button button-secondary" type="button"
          onClick={onReload}>Reload latest case</button>}
        <button className="button button-primary self-start" type="submit"><Save size={16} />
          {saving ? 'Saving…' : 'Save review'}
        </button>
      </fieldset>
    </form>
  </Card>
}

function ReviewHistory({ id, initial }: { id: string; initial: Page<ReviewEntry> }) {
  const [page, setPage] = useState(0)
  const history = useResource(useCallback(signal => page ? api.reviewHistory(id, { page, size: initial.size }, signal)
    : Promise.resolve(initial), [id, page, initial]))
  return <Card>
    <CardHeading title="Review history" />
    {history.loading ? <Loading label="Loading review history…" /> : history.error
      ? <ErrorNotice error={history.error} retry={history.reload} />
      : history.data && <>
        {history.data.items.length ? <ol className="review-history">{history.data.items.map(entry => <li key={entry.id}>
          <div><strong>{entry.reviewer}</strong><span>{date(entry.createdAt)}</span></div>
          <div><Badge value={entry.status} />{entry.resolution && <span>{readable(entry.resolution)}</span>}</div>
          <p>{entry.note}</p>
        </li>)}</ol> : <EmptyState title="No review notes yet" />}
        {history.data.totalElements > initial.size &&
          <Pagination page={page} size={initial.size} total={history.data.totalElements} noun="entries" onChange={setPage} />}
      </>}
  </Card>
}

export default function ReviewDetail() {
  const { reviewId = '' } = useParams()
  const detail = useResource(useCallback(signal => api.review(reviewId, signal), [reviewId]))
  const callId = detail.data?.machineAudit.callId
  const call = useResource(useCallback(signal => callId ? api.call(callId, signal) : Promise.resolve(null), [callId]))
  const [savedId, setSavedId] = useState('')
  return <>
    <Link className="back-link" to="/reviews"><ArrowLeft size={16} /> Review queue</Link>
    <Heading title={'Review case #' + reviewId} description={callId} />
    {savedId === reviewId && <p className="success-notice" role="status"><Check size={18} /> Review saved.</p>}
    {detail.loading && <Card><Loading label="Loading review case…" /></Card>}
    {detail.error && <ErrorNotice error={detail.error} retry={detail.reload} />}
    {detail.data && <div className="detail-grid">
      <div className="flex min-w-0 flex-col gap-5">
        {call.loading ? <Card><Loading label="Loading conversation…" /></Card>
          : call.error ? <ErrorNotice error={call.error} retry={call.reload} />
          : call.data && <Transcript call={call.data.call} findings={detail.data.machineAudit.findings} />}
        <AuditResultView audit={detail.data.machineAudit} auditId={detail.data.review.audit.auditId} />
      </div>
      <div className="flex min-w-0 flex-col gap-5">
        <ReviewForm key={reviewId + '/' + detail.data.review.version} review={detail.data.review}
          onSaved={() => { setSavedId(reviewId); detail.reload() }} onReload={detail.reload} />
        <ReviewHistory key={reviewId} id={reviewId} initial={detail.data.history} />
      </div>
    </div>}
  </>
}
