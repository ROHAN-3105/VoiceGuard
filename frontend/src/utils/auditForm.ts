import type { CallTranscript, Turn } from '../types/api'

export function prepareAudit(callId: string, agentId: string, timestamp: string, transcript: Turn[]): CallTranscript {
  if (!callId.trim() || callId.trim().length > 128) throw new Error('Enter a call ID of 1–128 characters.')
  if (!agentId.trim() || agentId.trim().length > 128) throw new Error('Enter an agent ID of 1–128 characters.')
  const when = new Date(timestamp)
  if (Number.isNaN(when.getTime())) throw new Error('Enter a valid call timestamp.')
  if (transcript.length === 0 || transcript.length > 500) throw new Error('Enter 1–500 conversation turns.')
  if (!transcript.some(turn => turn.speaker === 'AGENT')) throw new Error('Include at least one AGENT turn.')
  const invalidTurn = transcript.findIndex(turn => !turn.text.trim() || turn.text.length > 4000)
  if (invalidTurn >= 0) throw new Error('Enter 1–4,000 characters of text for turn ' + (invalidTurn + 1) + '.')
  return { callId: callId.trim(), agentId: agentId.trim(), timestamp: when.toISOString(),
    transcript: transcript.map(({ speaker, text }) => ({ speaker, text })) }
}
