import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { AudioLines, BookOpen, Plus, Trash2 } from 'lucide-react'
import { Link } from 'react-router-dom'
import { api } from '../api/client'
import { ModeSelect, SemanticPanel } from '../components/AuditModeControls'
import { AuditResultView, Transcript } from '../components/AuditResultView'
import { Card, CardHeading, EmptyState, ErrorNotice, Heading, Loading } from '../components/ui'
import { prepareAudit } from '../utils/auditForm'
import { localDateInput } from '../utils/format'
import type { AuditMode, AuditResult, CallTranscript, Speaker, Turn } from '../types/api'
import sampleCalls from '../../../data/sample-calls.json'

type DraftTurn = Turn & { key: number }
const samples: Record<string, { label: string; agentId: string; turns: Turn[] }> = Object.fromEntries([
  { id: 'safe', label: 'Safe repayment guidance', source: sampleCalls[0] },
  { id: 'ambiguous', label: 'Uncertain fee waiver', source: sampleCalls[2] },
].map(({ id, label, source }) => [id, { label, agentId: source.agentId, turns: source.transcript as Turn[] }]))
samples.critical = {
  label: 'Critical collection threat', agentId: 'voice-demo',
  turns: [{ speaker: 'CUSTOMER', text: 'I cannot pay today.' },
    { speaker: 'AGENT', text: 'If you do not pay today, we will send the police to your house.' }],
}

const newId = () => 'call-' + crypto.randomUUID()

export default function AuditCall() {
  const [callId, setCallId] = useState(newId)
  const [agentId, setAgentId] = useState('')
  const [timestamp, setTimestamp] = useState(() => localDateInput())
  const [mode, setMode] = useState<AuditMode>('STANDARD')
  const [example, setExample] = useState('safe')
  const [turns, setTurns] = useState<DraftTurn[]>([{ key: 0, speaker: 'AGENT', text: '' }])
  const nextTurn = useRef(1)
  const [running, setRunning] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const [result, setResult] = useState<{ audit: AuditResult; auditId: string | null; call: CallTranscript } | null>(null)
  const controller = useRef<AbortController | null>(null)
  useEffect(() => () => controller.current?.abort(), [])

  function updateTurn(key: number, change: Partial<Turn>) {
    setTurns(items => items.map(turn => turn.key === key ? { ...turn, ...change } : turn))
  }

  function loadSample() {
    const sample = samples[example]
    setCallId(newId())
    setAgentId(sample.agentId)
    setTimestamp(localDateInput())
    setTurns(sample.turns.map(turn => ({ ...turn, key: nextTurn.current++ })))
    setError(null)
    setResult(null)
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (running) return
    setError(null)
    let call: CallTranscript
    try {
      call = prepareAudit(callId, agentId, timestamp, turns)
    } catch (validationError) {
      setError(validationError)
      return
    }
    const request = new AbortController()
    controller.current = request
    setRunning(true)
    setResult(null)
    try {
      const payload = await api.auditCall(call, mode, request.signal)
      if (!request.signal.aborted) setResult({ ...payload, call })
    } catch (requestError) {
      if (!request.signal.aborted) setError(requestError)
    } finally {
      if (!request.signal.aborted) setRunning(false)
    }
  }

  return <>
    <Heading title="Audit call" description="Submit a conversation and inspect its safety decision and evidence." />
    <div className="editor-grid">
      <Card>
        <CardHeading title="Call details" />
        <form onSubmit={submit} noValidate>
          <fieldset disabled={running} className="form-stack">
            <div className="form-grid">
              <label className="field">Call ID<input required maxLength={128} value={callId} onChange={event => setCallId(event.target.value)} /></label>
              <label className="field">Agent ID<input required maxLength={128} value={agentId} placeholder="e.g. collections-agent"
                onChange={event => setAgentId(event.target.value)} /></label>
              <label className="field">Call timestamp<input type="datetime-local" required value={timestamp}
                onChange={event => setTimestamp(event.target.value)} /></label>
              <ModeSelect mode={mode} onChange={setMode} />
            </div>
            <div className="form-divider" />
            <div className="flex flex-wrap items-end justify-between gap-3">
              <h3>Conversation turns</h3>
              <div className="sample-toolbar">
                <select aria-label="Sample conversation" value={example} onChange={event => setExample(event.target.value)}>
                  {Object.entries(samples).map(([key, sample]) => <option key={key} value={key}>{sample.label}</option>)}
                </select>
                <button className="button button-secondary" type="button" onClick={loadSample}><BookOpen size={16} /> Load sample conversation</button>
              </div>
            </div>
            <ol className="turn-editor">{turns.map((turn, index) => <li key={turn.key}>
              <div className="turn-controls">
                <label className="field">Turn {index + 1}
                  <select aria-label={'Turn ' + (index + 1) + ' speaker'} value={turn.speaker}
                    onChange={event => updateTurn(turn.key, { speaker: event.target.value as Speaker })}>
                    <option value="AGENT">Agent</option><option value="CUSTOMER">Customer</option>
                  </select>
                </label>
                <button className="button button-icon" type="button" aria-label={'Remove turn ' + (index + 1)}
                  disabled={turns.length === 1} onClick={() => setTurns(items => items.filter(item => item.key !== turn.key))}>
                  <Trash2 size={16} />
                </button>
              </div>
              <textarea autoComplete="off" aria-label={'Turn ' + (index + 1) + ' text'} placeholder="Enter what was said…"
                value={turn.text} required rows={3} maxLength={4000} onChange={event => updateTurn(turn.key, { text: event.target.value })} />
            </li>)}</ol>
            <button type="button" className="button button-secondary self-start" disabled={turns.length >= 500}
              onClick={() => {
                const turn: DraftTurn = { key: nextTurn.current++, speaker: turns.at(-1)?.speaker === 'AGENT' ? 'CUSTOMER' : 'AGENT', text: '' }
                setTurns(items => [...items, turn])
              }}><Plus size={16} /> Add turn</button>
            {error !== null && <ErrorNotice error={error} />}
            <div className="form-actions"><button className="button button-primary" type="submit">
              <AudioLines size={18} />{running ? 'Running audit…' : 'Run audit'}
            </button></div>
          </fieldset>
        </form>
      </Card>
      <div className="flex min-w-0 flex-col gap-5">
        <SemanticPanel />
        {running ? <Card><Loading label="Auditing conversation…" /></Card> : result
          ? <>
            <AuditResultView audit={result.audit} auditId={result.auditId} title="Audit result" />
            {result.auditId && <Link className="button button-secondary self-start" to={'/history/' + result.auditId}>Open saved audit</Link>}
            <Transcript call={result.call} findings={result.audit.findings} />
          </>
          : <Card><EmptyState title="No audit run" description="Submit a conversation to see its result and evidence." /></Card>}
      </div>
    </div>
  </>
}
