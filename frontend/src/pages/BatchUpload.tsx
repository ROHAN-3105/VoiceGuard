import { useCallback, useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { Download, FileUp, UploadCloud } from 'lucide-react'
import { Link, useSearchParams } from 'react-router-dom'
import { api } from '../api/client'
import { ModeSelect } from '../components/AuditModeControls'
import { AuditResultView } from '../components/AuditResultView'
import { Badge, Card, CardHeading, EmptyState, ErrorNotice, Heading, Loading, Pagination } from '../components/ui'
import { terminalBatch, useBatchStatus } from '../hooks/useBatchStatus'
import { useResource } from '../hooks/useResource'
import type { AuditMode, BatchItem, BatchSummary } from '../types/api'
import { milliseconds, number, readable } from '../utils/format'
import sampleUrl from '../../../data/sample-upload.csv?url'

const PAGE_SIZE = 20

export default function BatchUpload() {
  const [params, setParams] = useSearchParams()
  const batchId = params.get('job') ?? ''
  const [file, setFile] = useState<File | null>(null)
  const [mode, setMode] = useState<AuditMode>('STANDARD')
  const [initial, setInitial] = useState<BatchSummary | null>(null)
  const [page, setPage] = useState(0)
  const [selected, setSelected] = useState<BatchItem | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [exporting, setExporting] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const [exportError, setExportError] = useState<unknown>(null)
  const request = useRef<AbortController | null>(null)
  const download = useRef<AbortController | null>(null)
  const key = useRef('')
  const batch = useBatchStatus(batchId, initial)
  const summary = batch.summary?.batchId === batchId ? batch.summary : null
  const resultCount = summary ? summary.completedCalls + summary.failedCalls + summary.rejectedCalls : 0
  const results = useResource(useCallback(signal => batchId && resultCount > 0
    ? api.batchItems(batchId, page, PAGE_SIZE, signal) : Promise.resolve(null), [batchId, page, resultCount]))
  useEffect(() => () => { request.current?.abort(); download.current?.abort() }, [])
  useEffect(() => { setPage(0); setSelected(null); setExportError(null) }, [batchId])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (submitting) return
    setError(null)
    if (!file || !file.size || !/\.(json|csv)$/i.test(file.name)) {
      setError(new Error('Choose a nonempty JSON or CSV transcript file.'))
      return
    }
    const controller = new AbortController()
    request.current = controller
    setSubmitting(true)
    try {
      key.current ||= crypto.randomUUID()
      const job = await api.upload(file, mode, key.current, controller.signal)
      if (!controller.signal.aborted) {
        setInitial(job)
        setParams({ job: job.batchId })
      }
    } catch (uploadError) {
      if (!controller.signal.aborted) setError(uploadError)
    } finally {
      if (!controller.signal.aborted) setSubmitting(false)
    }
  }

  async function exportBatch() {
    if (!summary || exporting || !terminalBatch(summary.status)) return
    const controller = new AbortController()
    download.current = controller
    setExporting(true)
    setExportError(null)
    try {
      const items: BatchItem[] = []
      const size = 100
      const first = await api.batchItems(summary.batchId, 0, size, controller.signal)
      items.push(...first.items)
      for (let position = 1; position * size < first.totalElements; position++) {
        items.push(...(await api.batchItems(summary.batchId, position, size, controller.signal)).items)
      }
      if (controller.signal.aborted) return
      const blob = new Blob([JSON.stringify({ summary, items }, null, 2)], { type: 'application/json' })
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.download = 'voiceguard-batch-' + summary.batchId + '.json'
      link.click()
      window.setTimeout(() => URL.revokeObjectURL(url), 1000)
    } catch (downloadError) {
      if (!controller.signal.aborted) setExportError(downloadError)
    } finally {
      if (!controller.signal.aborted) setExporting(false)
    }
  }

  return <>
    <Heading title="Batch upload" description="Audit a JSON or CSV file and follow the server’s processing progress."
      action={<a href={sampleUrl} download="voiceguard-sample.csv" className="button button-secondary"><Download size={17} /> Download sample CSV</a>} />
    <Card>
      <CardHeading title="Submit transcript file" description="Use the sample to match the supported CSV column order." />
      <form onSubmit={submit} noValidate>
        <fieldset disabled={submitting} className="form-stack">
          <div className="upload-grid">
            <label className="upload-zone"><FileUp size={28} aria-hidden="true" />
              <strong>Transcript file</strong><span>{file ? file.name : 'Choose a JSON or CSV file'}</span>
              <input type="file" aria-label="Transcript file" accept=".json,.csv,application/json,text/csv"
                onChange={event => { key.current = ''; setFile(event.target.files?.[0] ?? null) }} />
            </label>
            <div className="form-stack">
              <ModeSelect mode={mode} onChange={newMode => { key.current = ''; setMode(newMode) }} />
              <p className="muted text-sm">STANDARD runs Java checks. HYBRID can add optional local semantic analysis.</p>
              <button className="button button-primary self-start" type="submit"><UploadCloud size={17} />
                {submitting ? 'Submitting…' : 'Submit batch'}
              </button>
            </div>
          </div>
          {error !== null && <ErrorNotice error={error} />}
        </fieldset>
      </form>
    </Card>
    {batchId && <Card>
      <CardHeading title="Batch progress" description={batchId} action={summary && <Badge value={summary.status} />} />
      {!summary && !batch.error && <Loading label="Loading batch progress…" />}
      {batch.error ? <ErrorNotice error={batch.error} retry={batch.resume} />
        : batch.stopped && <p className="inform-note">Automatic polling paused. <button type="button"
          className="inline-link" onClick={batch.resume}>Resume polling</button></p>}
      {summary && <>
        <div className="progress-heading"><span>{number(resultCount)} of {number(summary.totalSubmittedCalls)} calls accounted for</span>
          <strong>{summary.progressPercentage}%</strong></div>
        <progress aria-label="Batch progress" className="batch-progress" max={100} value={summary.progressPercentage} />
        <dl className="batch-counts">
          {[
            ['Accepted', summary.acceptedCalls], ['Rejected', summary.rejectedCalls], ['Completed', summary.completedCalls],
            ['Failed', summary.failedCalls], ['Passed', summary.passedCalls], ['Violations', summary.violationCount],
            ['Review required', summary.reviewRequiredCount], ['Semantic incomplete', summary.semanticIncompleteCount],
          ].map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{number(Number(value))}</dd></div>)}
        </dl>
        <p className="muted text-sm">{summary.auditMode} · Elapsed {milliseconds(summary.durationMillis)}</p>
      </>}
    </Card>}
    {summary && <Card className="table-card">
      <CardHeading title="Batch results" description="Results appear as the backend saves each outcome."
        action={terminalBatch(summary.status) && <button className="button button-secondary" type="button" disabled={exporting}
          onClick={exportBatch}><Download size={16} /> {exporting ? 'Preparing…' : 'Download results'}</button>} />
      {exportError !== null && <ErrorNotice error={exportError} />}
      {results.loading ? <Loading label="Loading batch results…" /> : results.error
        ? <ErrorNotice error={results.error} retry={results.reload} />
        : results.data ? <>
          {results.data.items.length ? <div className="table-scroll"><table>
            <thead><tr><th>Row</th><th>Call ID</th><th>Batch outcome</th><th>Audit result</th><th>Reason</th><th>Inspect</th></tr></thead>
            <tbody>{results.data.items.map(item => <tr key={item.index}>
              <td>{item.index + 1}</td><td>{item.callId ?? '—'}</td><td><Badge value={item.status} /></td>
              <td>{item.audit ? <Badge value={item.audit.status} /> : '—'}</td>
              <td>{item.error ? readable(item.error) : '—'}</td>
              <td>{item.auditId ? <Link className="row-link" to={'/history/' + item.auditId}>Open audit</Link>
                : item.audit && <button className="inline-link" type="button" onClick={() => setSelected(item)}>Inspect result</button>}</td>
            </tr>)}</tbody>
          </table></div> : <EmptyState title="No completed rows on this page" />}
          <Pagination page={page} size={PAGE_SIZE} total={results.data.totalElements} noun="input rows" onChange={setPage} />
        </> : <EmptyState title="Waiting for the first result" />}
    </Card>}
    {selected?.audit && <AuditResultView audit={selected.audit} title="Batch audit result" />}
  </>
}
