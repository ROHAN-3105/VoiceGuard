import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import { api } from '../api/client'
import { SemanticAvailabilityInfo } from '../components/AuditModeControls'
import { AuditResultView, Transcript } from '../components/AuditResultView'
import AuditCall from '../pages/AuditCall'
import type { AuditResult, CallTranscript, SemanticAvailability } from '../types/api'
import { prepareAudit } from '../utils/auditForm'

const turn = { speaker: 'AGENT', text: '🚩 We will harm you if you do not pay.' } as const
const evidence = 'We will harm you'
const suspicious: AuditResult = {
  callId: 'test-audit', agentId: 'demo', status: 'REVIEW_REQUIRED', severity: 'CRITICAL',
  auditMode: 'HYBRID', semanticStatus: 'COMPLETED', semanticTiming: { wallNanos: 3e6, loadNanos: null, ollamaTotalNanos: 2e6, attempts: 1 },
  policyRevision: '1234567890abcdef', error: null,
  findings: [{
    policyId: 'POL-001', policyVersion: '1.1.0', category: 'THREAT', severity: 'CRITICAL', turnIndex: 0,
    speaker: 'AGENT', startOffset: 3, endOffset: 3 + evidence.length, evidence,
    explanation: 'Potential intimidation.', recommendedAction: 'Escalate to a reviewer.', detectorSource: 'SEMANTIC_AI', certainty: 'UNCERTAIN',
  }],
}
const call: CallTranscript = { callId: suspicious.callId, agentId: 'demo', timestamp: '2026-01-01T12:00:00Z', transcript: [turn] }
const unavailable: SemanticAvailability = { enabled: true, ollamaAvailable: false, modelAvailable: false,
  modelDigest: null, configuredModel: 'qwen2.5:1.5b', routingStrategy: 'ALL_CALLS' }
const json = (body: unknown, status = 200, headers?: HeadersInit) => new Response(JSON.stringify(body), {
  status, headers: { 'Content-Type': 'application/json', ...headers },
})

describe('audit outcome and local semantic status', () => {
  it('renders an uncertain semantic finding and highlights the exact UTF-16 span', () => {
    const rendered = render(<><AuditResultView audit={suspicious} /><Transcript call={call} findings={suspicious.findings} /></>)
    expect(screen.getByText('Review required')).toBeTruthy()
    expect(screen.queryByText('Confirmed', { exact: true })).toBeNull()
    for (const text of ['Uncertain', 'POL-001', 'Completed', 'Escalate to a reviewer.']) {
      expect(screen.getByText(text)).toBeTruthy()
    }
    expect(screen.getByText(/Semantic AI/)).toBeTruthy()
    expect(screen.getByText(/Semantic request 3 ms/)).toBeTruthy()
    expect(rendered.container.querySelector('mark')?.textContent).toBe(evidence)
  })

  it('does not highlight evidence whose offsets no longer match', () => {
    const rendered = render(<Transcript call={call} findings={[{ ...suspicious.findings[0], startOffset: 0 }]} />)
    expect(rendered.container.querySelector('mark')).toBeNull()
  })

  it('shows actual Ollama and configured model availability', () => {
    const { rerender } = render(<SemanticAvailabilityInfo status={unavailable} />)
    expect(screen.getByText('Enabled')).toBeTruthy()
    expect(screen.getByText('Unavailable', { exact: true })).toBeTruthy()
    rerender(<SemanticAvailabilityInfo status={{ ...unavailable, enabled: false, ollamaAvailable: true, modelAvailable: true }} />)
    expect(screen.getByText('Disabled')).toBeTruthy()
    expect(screen.getByText('Available', { exact: true })).toBeTruthy()
  })
})

describe('audit input and API errors', () => {
  it('rejects malformed calls and preserves original transcript whitespace', () => {
    expect(() => prepareAudit(' ', 'demo', call.timestamp, [turn])).toThrow('call ID')
    expect(() => prepareAudit(call.callId, 'demo', 'invalid', [turn])).toThrow('timestamp')
    expect(() => prepareAudit(call.callId, 'demo', call.timestamp, [{ speaker: 'CUSTOMER', text: 'Hello' }])).toThrow('AGENT')
    expect(() => prepareAudit(call.callId, 'demo', call.timestamp, [{ ...turn, text: ' ' }])).toThrow('turn 1')
    const text = ' ' + turn.text
    expect(prepareAudit(call.callId, 'demo', call.timestamp, [{ ...turn, text }]).transcript[0].text).toBe(text)
  })

  it('surfaces backend conflict and rate-limit errors', async () => {
    vi.stubGlobal('fetch', vi.fn()
      .mockResolvedValueOnce(json({ issues: [{ field: 'callId', message: 'Existing call content differs.' }] }, 409))
      .mockResolvedValueOnce(json({}, 429)))
    await expect(api.auditCall(call, 'STANDARD')).rejects.toMatchObject({ status: 409, issues: ['Existing call content differs.'] })
    await expect(api.auditCall(call, 'STANDARD')).rejects.toThrow('capacity is full')
  })

  it('preserves a structured machine error and its persisted audit ID', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json({ ...suspicious, status: 'ERROR', error: 'AUDIT_FAILED' },
      500, { 'X-Audit-Id': '46' })))
    await expect(api.auditCall(call, 'STANDARD')).resolves.toMatchObject({
      auditId: '46', audit: { status: 'ERROR', error: 'AUDIT_FAILED' },
    })
  })

  it('sends no audit when form validation fails, then submits a sample in STANDARD mode', async () => {
    const fetch = vi.fn((url: string) => Promise.resolve(url.endsWith('/semantic/status') ? json(unavailable)
      : json({ ...suspicious, auditMode: 'STANDARD', status: 'PASS', findings: [], semanticStatus: 'DISABLED', semanticTiming: null })))
    vi.stubGlobal('fetch', fetch)
    const user = userEvent.setup()
    render(<MemoryRouter><AuditCall /></MemoryRouter>)
    await user.click(screen.getByRole('button', { name: 'Run audit' }))
    expect((await screen.findByRole('alert')).textContent).toContain('Enter an agent ID')
    expect(fetch.mock.calls.filter(([url]) => url.includes('/audit/call'))).toHaveLength(0)
    await user.click(screen.getByRole('button', { name: 'Load sample conversation' }))
    await user.click(screen.getByRole('button', { name: 'Run audit' }))
    expect(await screen.findByText('Pass', { exact: true })).toBeTruthy()
    expect(fetch.mock.calls.some(([url]) => url.endsWith('/audit/call?mode=STANDARD'))).toBe(true)
  })
})
