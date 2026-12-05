import { useCallback } from 'react'
import { ArrowUpRight } from 'lucide-react'
import { Link } from 'react-router-dom'
import { api } from '../api/client'
import { Badge, Card, CardHeading, EmptyState, ErrorNotice, Heading, Loading, Pagination } from '../components/ui'
import { useListQuery } from '../hooks/useListQuery'
import { useResource } from '../hooks/useResource'
import { reviewStatuses } from '../types/api'
import { date, readable } from '../utils/format'

export default function ReviewQueue() {
  const list = useListQuery()
  const { filters, params } = list
  const selection = params.get('reviewStatus') ?? 'OPEN'
  const reviewStatus = reviewStatuses.find(status => status === selection)
  const reviews = useResource(useCallback(signal => api.reviews({ ...filters, reviewStatus }, signal), [filters, reviewStatus]))

  return <>
    <Heading title="Review queue" description="Inspect machine findings, record reviewer notes, and resolve cases." />
    <Card>
      <form key={list.formKey} onSubmit={list.apply} className="form-stack">
        <div className="filter-grid">
          <label className="field">Search<input type="search" name="q" maxLength={128} defaultValue={filters.q} placeholder="Call ID or agent ID" /></label>
          <label className="field">Review status<select name="reviewStatus" defaultValue={reviewStatus ?? 'ALL'}>
            <option value="ALL">All review states</option>
            {reviewStatuses.map(status => <option key={status} value={status}>{readable(status)}</option>)}
          </select></label>
          <label className="field">Sort by<select name="sort" defaultValue={filters.sort}>
            <option value="NEWEST">Recently updated</option><option value="OLDEST">Oldest update first</option>
          </select></label>
        </div>
        <div className="flex flex-wrap gap-2">
          <button type="submit" className="button button-primary">Apply filters</button>
          <button type="button" className="button button-quiet" onClick={list.clear}>Reset filters</button>
        </div>
      </form>
    </Card>
    <Card className="table-card">
      <CardHeading title="Review cases" />
      {reviews.loading ? <Loading label="Loading review cases…" /> : reviews.error
        ? <ErrorNotice error={reviews.error} retry={reviews.reload} />
        : reviews.data && (reviews.data.items.length ? <>
          <div className="table-scroll"><table>
            <thead><tr><th>Case</th><th>Call ID</th><th>Agent ID</th><th>Mode</th><th>Review status</th><th>Resolution</th><th>Updated</th></tr></thead>
            <tbody>{reviews.data.items.map(review => <tr key={review.reviewId}>
              <td><Link className="row-link" to={'/reviews/' + review.reviewId}>#{review.reviewId}<ArrowUpRight size={13} /></Link></td>
              <td><Link className="row-link" to={'/reviews/' + review.reviewId}>{review.audit.callId}</Link></td>
              <td>{review.audit.agentId}</td><td><Badge value={review.audit.auditMode} /></td>
              <td><Badge value={review.status} /></td><td>{review.resolution ? readable(review.resolution) : '—'}</td>
              <td className="whitespace-nowrap">{date(review.updatedAt)}</td>
            </tr>)}</tbody>
          </table></div>
          <Pagination page={list.page} size={list.size} total={reviews.data.totalElements} noun="cases" onChange={list.changePage} />
        </> : <EmptyState title="No review cases match" description="Cases appear when the engine requests human review."
          action={list.page > 0 && <button className="button button-secondary" type="button" onClick={() => list.changePage(0)}>First page</button>} />)}
    </Card>
  </>
}
