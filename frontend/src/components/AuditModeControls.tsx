import { Cpu, ShieldCheck } from 'lucide-react'
import { api } from '../api/client'
import { useResource } from '../hooks/useResource'
import type { AuditMode, SemanticAvailability } from '../types/api'
import { Card, CardHeading, ErrorNotice, Loading } from './ui'

export function ModeSelect({ mode, onChange }: { mode: AuditMode; onChange: (mode: AuditMode) => void }) {
  return <label className="field">Audit mode
    <select value={mode} onChange={event => onChange(event.target.value as AuditMode)}>
      <option value="STANDARD">STANDARD</option><option value="HYBRID">HYBRID</option>
    </select>
  </label>
}

export function SemanticAvailabilityInfo({ status }: { status: SemanticAvailability }) {
  return <dl className="semantic-status">
    <div><dt>Semantic analysis</dt><dd className={status.enabled ? 'text-good' : 'muted'}>{status.enabled ? 'Enabled' : 'Disabled'}</dd></div>
    <div><dt>Ollama</dt><dd className={status.ollamaAvailable ? 'text-good' : 'text-warning'}>{status.ollamaAvailable ? 'Available' : 'Unavailable'}</dd></div>
    <div><dt>Configured model</dt><dd>{status.configuredModel} · {status.modelAvailable ? 'Installed' : 'Unavailable'}</dd></div>
  </dl>
}

export function SemanticPanel() {
  const state = useResource(api.semantic)
  return <Card>
    <CardHeading title="Semantic analysis" description="Local inference availability" />
    {state.loading ? <Loading label="Checking Ollama…" /> : state.error
      ? <ErrorNotice error={state.error} retry={state.reload} />
      : state.data && <SemanticAvailabilityInfo status={state.data} />}
    <div className="mode-note"><ShieldCheck size={17} /><p><strong>STANDARD</strong> runs deterministic and contextual Java checks.</p></div>
    <div className="mode-note"><Cpu size={17} /><p><strong>HYBRID</strong> adds optional Ollama analysis. Semantic findings may require human review. Confirmed violations retain their original status.</p></div>
  </Card>
}
