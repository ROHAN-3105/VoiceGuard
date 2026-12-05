import { useCallback, useMemo, useState } from 'react'
import { Activity, ArrowUpRight, CircleAlert, CircleCheck, ClipboardCheck, ListTodo, ShieldAlert, ShieldX } from 'lucide-react'
import { Link } from 'react-router-dom'
import { Area, AreaChart, CartesianGrid, Cell, Pie, PieChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { api } from '../api/client'
import { Badge, Card, CardHeading, EmptyState, ErrorNotice, Heading, Loading } from '../components/ui'
import { useResource } from '../hooks/useResource'
import type { AuditSummary, CountByPolicy, DashboardSummary, Trend } from '../types/api'
import { date, day, number, utcRange } from '../utils/format'

const segments = [
  { key: 'PASS', label: 'Passed', color: '#16a079' },
  { key: 'VIOLATION', label: 'Violations', color: '#df5662' },
  { key: 'REVIEW_REQUIRED', label: 'Review required', color: '#e4a137' },
  { key: 'ERROR', label: 'Errors', color: '#66758e' },
] as const

function Distribution({ summary }: { summary: DashboardSummary }) {
  const statuses = segments.map(item => ({ ...item, value: summary.auditStatuses[item.key] }))
  const chart = summary.audits ? statuses : [{ label: 'No audits', value: 1, color: '#e9eef6' }]
  return <div className="distribution-layout">
    <div className="donut" aria-label={summary.audits ? 'Audit outcome distribution' : 'No audits yet'}>
      <ResponsiveContainer width="100%" height="100%">
        <PieChart><Pie data={chart} dataKey="value" nameKey="label" innerRadius="72%" outerRadius="96%"
          stroke="none" startAngle={90} endAngle={-270} isAnimationActive={false}>
          {chart.map(item => <Cell key={item.label} fill={item.color} />)}
        </Pie>{summary.audits > 0 && <Tooltip />}</PieChart>
      </ResponsiveContainer>
      <div className="donut-label"><strong>{number(summary.audits)}</strong><span>Total audits</span></div>
    </div>
    <ul className="chart-legend">{statuses.map(item => <li key={item.key}>
      <span className="legend-dot" style={{ background: item.color }} /><span>{item.label}</span><strong>{number(item.value)}</strong>
    </li>)}</ul>
  </div>
}

function AuditTrend({ data }: { data: Trend[] }) {
  return <>
    <div className="trend-chart">
      <ResponsiveContainer width="100%" height="100%">
        <AreaChart data={data} margin={{ top: 12, right: 13, bottom: 5, left: -24 }}>
          <CartesianGrid vertical={false} stroke="#e8edf5" strokeDasharray="4 4" />
          <XAxis dataKey="date" tickFormatter={day} minTickGap={32} axisLine={false} tickLine={false}
            tickMargin={12} tick={{ fontSize: 11, fill: '#65758d' }} />
          <YAxis allowDecimals={false} domain={[0, (max: number) => Math.max(4, max)]}
            tickCount={5} axisLine={false} tickLine={false} tick={{ fontSize: 11, fill: '#65758d' }} />
          <Tooltip labelFormatter={value => day(String(value))} />
          <Area type="monotone" dataKey="audits" name="Audits" stroke="#476ad2" fill="#dfe8ff" strokeWidth={2}
            isAnimationActive={false} />
        </AreaChart>
      </ResponsiveContainer>
    </div>
    {!data.some(row => row.audits > 0) && <p className="chart-footnote">No audits recorded in this period.</p>}
  </>
}

function RecentAudits({ rows }: { rows: AuditSummary[] }) {
  if (!rows.length) return <EmptyState title="No audits yet" description="Completed audits will appear here."
    action={<Link className="button button-secondary" to="/audit">Audit a call</Link>} />
  return <div className="table-scroll"><table>
    <thead><tr><th>Call ID</th><th>Mode</th><th>Status</th><th>Audited</th></tr></thead>
    <tbody>{rows.map(row => <tr key={row.auditId}>
      <td><Link className="row-link" to={'/history/' + row.auditId}>{row.callId}<ArrowUpRight size={13} /></Link></td>
      <td><Badge value={row.auditMode} /></td>
      <td><Badge value={row.status} /></td>
      <td className="whitespace-nowrap">{date(row.createdAt)}</td>
    </tr>)}</tbody>
  </table></div>
}

function PolicyDistribution({ policies }: { policies: CountByPolicy[] }) {
  if (!policies.length) return <EmptyState title="No policy findings" description="Policy activity appears when audits record findings." />
  const max = Math.max(...policies.map(policy => policy.findings), 1)
  return <ul className="policy-bars">{policies.map(policy => <li key={policy.policyId}>
    <Link to={'/violations?policyId=' + encodeURIComponent(policy.policyId)}>{policy.policyId}</Link>
    <span className="policy-bar"><span style={{ width: (100 * policy.findings / max) + '%' }} /></span>
    <strong>{number(policy.findings)}</strong>
  </li>)}</ul>
}

export default function Dashboard() {
  const [days, setDays] = useState(30)
  const range = useMemo(() => utcRange(days), [days])
  const summary = useResource(api.dashboard)
  const policies = useResource(api.policyCounts)
  const trends = useResource(useCallback(signal => api.trends(range.from, range.to, signal), [range]))
  const critical = useResource(useCallback(signal => api.audits({ status: 'VIOLATION', severity: 'CRITICAL', size: 1 }, signal), []))
  const data = summary.data
  const metrics = [
    { title: 'Audited calls', value: data?.calls, icon: Activity, tone: 'blue', detail: 'Distinct call IDs' },
    { title: 'Passed', value: data?.auditStatuses.PASS, icon: CircleCheck, tone: 'green', detail: 'Pass outcomes' },
    { title: 'Violations', value: data?.auditStatuses.VIOLATION, icon: ShieldX, tone: 'red', detail: 'Confirmed outcomes' },
    { title: 'Review required', value: data?.auditStatuses.REVIEW_REQUIRED, icon: ListTodo, tone: 'amber', detail: 'Machine outcomes' },
    { title: 'Critical violations', value: critical.data?.totalElements, icon: ShieldAlert, tone: 'red', detail: 'Critical severity audits' },
    { title: 'Errors', value: data?.auditStatuses.ERROR, icon: CircleAlert, tone: 'slate', detail: 'Failed audit outcomes' },
  ]
  return <>
    <Heading title="Dashboard" description="Monitor voice-agent audits, policy findings, and review activity."
      action={<Link to="/reviews" className="button button-secondary"><ClipboardCheck size={17} /> Review queue</Link>} />
    <div className="section-heading"><h2>Audit overview</h2><span>All recorded activity</span></div>
    {summary.error && <ErrorNotice error={summary.error} retry={summary.reload} />}
    {critical.error && <ErrorNotice error={critical.error} retry={critical.reload} />}
    <div className="metrics-grid" aria-label="Audit overview" aria-busy={summary.loading || critical.loading}>
      {metrics.map(({ title, value, icon: Icon, tone, detail }) => <Card className="metric" key={title}>
        <div className="metric-top"><span>{title}</span><span className={'metric-icon tone-' + tone}><Icon size={17} /></span></div>
        <strong className="metric-number">{value !== undefined ? number(value) : '—'}</strong>
        <span className="metric-caption">{detail}</span>
      </Card>)}
    </div>
    <div className="dashboard-grid dashboard-charts">
      <Card>
        <CardHeading title="Audit activity" description="Daily audit volume · UTC"
          action={<select aria-label="Audit activity range" value={days} onChange={event => setDays(Number(event.target.value))}>
            {[7, 30, 90].map(value => <option key={value} value={value}>Last {value} days</option>)}
          </select>} />
        {trends.loading ? <Loading label="Loading audit activity…" /> : trends.error ? <ErrorNotice error={trends.error} retry={trends.reload} />
          : trends.data && <AuditTrend data={trends.data} />}
      </Card>
      <Card>
        <CardHeading title="Audit outcomes" description="Distribution across all recorded audits" />
        {summary.loading ? <Loading /> : data ? <Distribution summary={data} /> : <EmptyState title="Outcomes unavailable" />}
      </Card>
    </div>
    <div className="dashboard-grid">
      <Card className="table-card">
        <CardHeading title="Recent audits" description="Latest saved decisions"
          action={<Link className="button button-secondary" to="/history">View history <ArrowUpRight size={14} /></Link>} />
        {summary.loading ? <Loading /> : data ? <RecentAudits rows={data.recentAudits} /> : <EmptyState title="Recent audits unavailable" />}
      </Card>
      <Card>
        <CardHeading title="Findings by policy" description="Confirmed and uncertain findings"
          action={<Link className="icon-link" to="/violations" aria-label="View policy findings"><ArrowUpRight size={19} /></Link>} />
        {policies.loading ? <Loading /> : policies.error ? <ErrorNotice error={policies.error} retry={policies.reload} />
          : policies.data && <PolicyDistribution policies={policies.data} />}
      </Card>
    </div>
  </>
}
