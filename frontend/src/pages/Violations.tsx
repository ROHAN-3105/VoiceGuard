import { useCallback } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../api/client'
import { Badge, Card, CardHeading, EmptyState, ErrorNotice, Heading, Loading, Pagination } from '../components/ui'
import { useListQuery } from '../hooks/useListQuery'
import { useResource } from '../hooks/useResource'
import { severities } from '../types/api'
import { readable } from '../utils/format'

export default function Violations() {
  const list = useListQuery()
  const { filters } = list
  const findings = useResource(useCallback(signal => api.violations(filters, signal), [filters]))
  return <>
    <Heading title="Violations" description="Inspect recorded findings and their evidence. Certainty distinguishes confirmed and uncertain findings." />
    <Card>
      <form key={list.formKey} onSubmit={list.apply} className="form-stack">
        <div className="filter-grid">
          <label className="field">Search<input type="search" name="q" maxLength={128} defaultValue={filters.q} placeholder="Call ID or agent ID" /></label>
          <label className="field">Severity<select name="severity" defaultValue={filters.severity ?? ''}>
            <option value="">All severities</option>{severities.map(severity => <option key={severity} value={severity}>{readable(severity)}</option>)}
          </select></label>
          <label className="field">Policy ID<input name="policyId" maxLength={32} defaultValue={filters.policyId} placeholder="e.g. POL-001" /></label>
          <label className="field">Sort by<select name="sort" defaultValue={filters.sort}>
            <option value="NEWEST">Newest first</option><option value="OLDEST">Oldest first</option>
          </select></label>
        </div>
        <div className="flex flex-wrap gap-2">
          <button className="button button-primary" type="submit">Apply filters</button>
          <button className="button button-quiet" type="button" onClick={list.clear}>Clear filters</button>
        </div>
      </form>
    </Card>
    <Card className="table-card">
      <CardHeading title="Policy findings" />
      {findings.loading ? <Loading label="Loading policy findings…" /> : findings.error
        ? <ErrorNotice error={findings.error} retry={findings.reload} />
        : findings.data && (findings.data.items.length ? <>
          <div className="table-scroll"><table className="findings-table">
            <thead><tr><th>Call ID</th><th>Policy / Category</th><th>Severity</th><th>Source / Certainty</th><th>Evidence / Recommended action</th></tr></thead>
            <tbody>{findings.data.items.map(({ finding, audit, findingId }) => <tr key={findingId}>
              <td><Link className="row-link" to={'/history/' + audit.auditId}>{audit.callId}</Link></td>
              <td><strong>{finding.policyId}</strong><span className="table-subtitle">{readable(finding.category)}</span></td>
              <td><Badge value={finding.severity} /></td>
              <td><span className="table-source">{readable(finding.detectorSource)}</span><Badge value={finding.certainty} /></td>
              <td><blockquote>{finding.evidence}</blockquote><span className="table-subtitle">{finding.recommendedAction}</span></td>
            </tr>)}</tbody>
          </table></div>
          <Pagination page={list.page} size={list.size} total={findings.data.totalElements} noun="findings" onChange={list.changePage} />
        </> : <EmptyState title="No findings match" description="Change the filters to search other findings."
          action={list.page > 0 && <button className="button button-secondary" type="button" onClick={() => list.changePage(0)}>First page</button>} />)}
    </Card>
  </>
}
