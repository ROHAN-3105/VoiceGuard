import { useCallback } from 'react'
import { ArrowLeft } from 'lucide-react'
import { Link, useParams } from 'react-router-dom'
import { api } from '../api/client'
import { AuditResultView, Transcript } from '../components/AuditResultView'
import { Card, ErrorNotice, Heading, Loading } from '../components/ui'
import { useResource } from '../hooks/useResource'
import { date } from '../utils/format'

export default function AuditDetail() {
  const { auditId = '' } = useParams()
  const detail = useResource(useCallback(signal => api.audit(auditId, signal), [auditId]))
  const callId = detail.data?.audit.callId
  const call = useResource(useCallback(signal => callId ? api.call(callId, signal) : Promise.resolve(null), [callId]))
  return <>
    <Link to="/history" className="back-link"><ArrowLeft size={16} /> Audit history</Link>
    <Heading title={callId ?? 'Audit details'} description={detail.data
      ? detail.data.audit.agentId + ' · Audited ' + date(detail.data.createdAt) : undefined} />
    {detail.loading && <Card><Loading label="Loading audit details…" /></Card>}
    {detail.error && <ErrorNotice error={detail.error} retry={detail.reload} />}
    {detail.data && <div className="detail-grid">
      {call.loading ? <Card><Loading label="Loading conversation…" /></Card>
        : call.error ? <ErrorNotice error={call.error} retry={call.reload} />
        : call.data && <Transcript call={call.data.call} findings={detail.data.audit.findings} />}
      <AuditResultView audit={detail.data.audit} auditId={detail.data.auditId} />
    </div>}
  </>
}
