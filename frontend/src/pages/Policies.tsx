import { Fingerprint } from 'lucide-react'
import { api } from '../api/client'
import { Badge, Card, CardHeading, EmptyState, ErrorNotice, Heading, Loading } from '../components/ui'
import { useResource } from '../hooks/useResource'
import { readable } from '../utils/format'

export default function Policies() {
  const policies = useResource(api.policies)
  return <>
    <Heading title="Safety policies" description="Read the policy catalog active on the audit engine." />
    {policies.loading && <Card><Loading label="Loading policy catalog…" /></Card>}
    {policies.error && <ErrorNotice error={policies.error} retry={policies.reload} />}
    {policies.data && <>
      <Card className="catalog-revision">
        <Fingerprint size={21} /><div><strong>Policy revision</strong><code>{policies.data.policyRevision}</code></div>
      </Card>
      {policies.data.policies.length ? <div className="catalog-grid">
        {policies.data.policies.map(policy => <Card key={policy.id} className="policy-card">
          <CardHeading title={policy.name} description={policy.id + ' · v' + policy.version}
            action={<Badge value={policy.severity} />} />
          <p>{policy.description}</p>
          <dl className="audit-meta">
            <div><dt>Category</dt><dd>{readable(policy.rule)}</dd></div>
            <div><dt>Detector</dt><dd>{readable(policy.detectorType)}</dd></div>
            <div><dt>Status</dt><dd>{policy.enabled ? 'Enabled' : 'Disabled'}</dd></div>
          </dl>
        </Card>)}
      </div> : <Card><EmptyState title="No policies available" /></Card>}
    </>}
  </>
}
