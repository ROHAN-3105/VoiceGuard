import { useCallback } from 'react'
import { ArrowUpRight, SlidersHorizontal } from 'lucide-react'
import { Link } from 'react-router-dom'
import { api } from '../api/client'
import { Badge, Card, CardHeading, EmptyState, ErrorNotice, Heading, Loading, Pagination } from '../components/ui'
import { useListQuery } from '../hooks/useListQuery'
import { useResource } from '../hooks/useResource'
import { auditModes, auditStatuses, severities } from '../types/api'
import { date, readable } from '../utils/format'

export default function AuditHistory() {
  const list = useListQuery()
  const { filters, params } = list
  const audits = useResource(useCallback(signal => api.audits(filters, signal), [filters]))

  return <>
    <Heading title="Audit history" description="Find saved audit attempts and open the original conversation and evidence." />
    <Card>
      <form key={list.formKey} onSubmit={list.apply} className="form-stack">
        <div className="filter-grid">
          <label className="field">Search<input type="search" name="q" placeholder="Call ID or agent ID" maxLength={128} defaultValue={filters.q} /></label>
          <label className="field">Status<select name="status" defaultValue={filters.status ?? ''}>
            <option value="">All statuses</option>{auditStatuses.map(status => <option key={status} value={status}>{readable(status)}</option>)}
          </select></label>
          <label className="field">Mode<select name="mode" defaultValue={filters.mode ?? ''}>
            <option value="">All modes</option>{auditModes.map(mode => <option key={mode} value={mode}>{mode}</option>)}
          </select></label>
          <label className="field">Sort by<select name="sort" defaultValue={filters.sort}>
            <option value="NEWEST">Newest first</option><option value="OLDEST">Oldest first</option>
          </select></label>
        </div>
        <details className="advanced-filters" open={Boolean(filters.callId || filters.agentId || filters.policyId || filters.severity || filters.from || filters.to) || undefined}>
          <summary><SlidersHorizontal size={16} /> More filters</summary>
          <div className="filter-grid">
            <label className="field">Exact call ID<input name="callId" maxLength={128} defaultValue={filters.callId} /></label>
            <label className="field">Exact agent ID<input name="agentId" maxLength={128} defaultValue={filters.agentId} /></label>
            <label className="field">Policy ID<input name="policyId" maxLength={32} placeholder="e.g. POL-001" defaultValue={filters.policyId} /></label>
            <label className="field">Severity<select name="severity" defaultValue={filters.severity ?? ''}>
              <option value="">All severities</option>{severities.map(severity => <option key={severity} value={severity}>{readable(severity)}</option>)}
            </select></label>
            <label className="field">From date (UTC)<input type="date" name="from" defaultValue={params.get('from') ?? ''} /></label>
            <label className="field">Before date (UTC)<input type="date" name="to" defaultValue={params.get('to') ?? ''} /></label>
          </div>
        </details>
        <div className="flex flex-wrap gap-2">
          <button className="button button-primary" type="submit">Apply filters</button>
          <button className="button button-quiet" type="button" onClick={list.clear}>Clear filters</button>
        </div>
      </form>
    </Card>
    <Card className="table-card">
      <CardHeading title="Saved audits" />
      {audits.loading ? <Loading label="Loading audit history…" /> : audits.error
        ? <ErrorNotice error={audits.error} retry={audits.reload} />
        : audits.data && (audits.data.items.length ? <>
          <div className="table-scroll"><table>
            <thead><tr><th>Call ID</th><th>Agent ID</th><th>Audited</th><th>Mode</th><th>Status</th><th>Severity</th></tr></thead>
            <tbody>{audits.data.items.map(audit => <tr key={audit.auditId}>
              <td><Link className="row-link" to={'/history/' + audit.auditId}>{audit.callId}<ArrowUpRight size={14} /></Link></td>
              <td>{audit.agentId}</td><td className="whitespace-nowrap">{date(audit.createdAt)}</td>
              <td><Badge value={audit.auditMode} /></td><td><Badge value={audit.status} /></td>
              <td><Badge value={audit.severity} /></td>
            </tr>)}</tbody>
          </table></div>
          <Pagination page={list.page} size={list.size} total={audits.data.totalElements} noun="audits" onChange={list.changePage} />
        </> : <EmptyState title="No audits match" description="Change the filters or submit a conversation."
          action={list.page > 0 && <button className="button button-secondary" type="button" onClick={() => list.changePage(0)}>First page</button>} />)}
    </Card>
  </>
}
