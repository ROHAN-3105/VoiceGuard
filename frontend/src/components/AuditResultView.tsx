import { Fragment } from 'react'
import { Clock3, Fingerprint, MapPin } from 'lucide-react'
import type { AuditResult, CallTranscript, Violation } from '../types/api'
import { date, milliseconds, readable } from '../utils/format'
import { Badge, Card, CardHeading, EmptyState } from './ui'

export function FindingDetail({ finding }: { finding: Violation }) {
  return <article className="finding">
    <div className="finding-header">
      <div><strong>{finding.policyId}</strong><span className="muted"> · v{finding.policyVersion}</span>
        <p>{readable(finding.category)}</p></div>
      <div className="badge-group"><Badge value={finding.severity} /><Badge value={finding.certainty} /></div>
    </div>
    <blockquote>{finding.evidence}</blockquote>
    <p className="finding-location"><MapPin size={14} /> Turn {finding.turnIndex + 1} · {readable(finding.speaker)} · {readable(finding.detectorSource)}</p>
    <dl className="finding-description">
      <div><dt>Explanation</dt><dd>{finding.explanation}</dd></div>
      <div><dt>Recommended action</dt><dd>{finding.recommendedAction}</dd></div>
    </dl>
  </article>
}

function markedText(text: string, index: number, speaker: string, findings: Violation[]) {
  const spans = findings.filter(finding => finding.turnIndex === index && finding.speaker === speaker
    && finding.startOffset >= 0 && finding.endOffset > finding.startOffset && finding.endOffset <= text.length
    && text.slice(finding.startOffset, finding.endOffset) === finding.evidence)
    .map(finding => [finding.startOffset, finding.endOffset])
    .sort((a, b) => a[0] - b[0])
  const merged: number[][] = []
  for (const [start, end] of spans) {
    const last = merged.at(-1)
    if (last && start <= last[1]) last[1] = Math.max(end, last[1])
    else merged.push([start, end])
  }
  return <>
    {merged.map(([start, end], position) => <Fragment key={start}>
      {text.slice(position ? merged[position - 1][1] : 0, start)}
      <mark>{text.slice(start, end)}</mark>
    </Fragment>)}
    {text.slice(merged.at(-1)?.[1] ?? 0)}
  </>
}

export function Transcript({ call, findings }: { call: CallTranscript; findings: Violation[] }) {
  return <Card>
    <CardHeading title="Conversation" description={date(call.timestamp)} />
    <ol className="transcript">
      {call.transcript.map((turn, index) => <li key={index}>
        <div><Badge value={turn.speaker} /><span>Turn {index + 1}</span></div>
        <p>{markedText(turn.text, index, turn.speaker, findings)}</p>
      </li>)}
    </ol>
  </Card>
}

export function AuditResultView({ audit, auditId, title = 'Machine audit' }: {
  audit: AuditResult; auditId?: string | number | null; title?: string
}) {
  const timing = audit.semanticTiming
  return <Card className="audit-result">
    <CardHeading title={title} description={audit.callId} action={<Badge value={audit.status} />} />
    {audit.status === 'REVIEW_REQUIRED' && <p className="inform-note">This audit requires human review. Uncertain findings do not count as confirmed violations.</p>}
    {audit.error && <p role="alert" className="inline-error">{readable(audit.error)}</p>}
    <dl className="audit-meta">
      <div><dt>Severity</dt><dd><Badge value={audit.severity} /></dd></div>
      <div><dt>Audit mode</dt><dd><Badge value={audit.auditMode} /></dd></div>
      <div><dt>Semantic status</dt><dd><Badge value={audit.semanticStatus} /></dd></div>
      {auditId && <div><dt>Audit ID</dt><dd>#{auditId}</dd></div>}
    </dl>
    <p className="revision"><Fingerprint size={15} /> <span>Policy revision</span>
      <code title={audit.policyRevision}>{audit.policyRevision.slice(0, 12)}</code></p>
    {timing && <p className="timing"><Clock3 size={15} /><span>Semantic request {milliseconds(timing.wallNanos / 1e6)}
      {' · '}{timing.attempts} {timing.attempts === 1 ? 'attempt' : 'attempts'}
      {timing.loadNanos !== null && ' · Load ' + milliseconds(timing.loadNanos / 1e6)}
      {timing.ollamaTotalNanos !== null && ' · Ollama ' + milliseconds(timing.ollamaTotalNanos / 1e6)}</span></p>}
    {audit.findings.length ? <div className="finding-list">
      <h3>Findings <span>{audit.findings.length}</span></h3>
      {audit.findings.map((finding, index) => <FindingDetail key={index} finding={finding} />)}
    </div> : <EmptyState title="No recorded findings" description={audit.status === 'PASS'
      ? 'The audit passed the checks that ran.' : 'Refer to the audit and semantic status for this outcome.'} />}
  </Card>
}
