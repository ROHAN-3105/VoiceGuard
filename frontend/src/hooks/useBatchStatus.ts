import { useEffect, useState } from 'react'
import { api } from '../api/client'
import type { BatchStatus, BatchSummary } from '../types/api'

const POLL_MS = 2000
const POLL_LIMIT = 5 * 60_000
export const terminalBatch = (status: BatchStatus) => status !== 'QUEUED' && status !== 'RUNNING'

export function useBatchStatus(id: string, initial: BatchSummary | null) {
  const [state, setState] = useState<{ summary: BatchSummary | null; error: unknown; stopped: boolean }>(
    { summary: null, error: null, stopped: false },
  )
  const [attempt, setAttempt] = useState(0)
  useEffect(() => {
    const controller = new AbortController()
    let timer: number | undefined
    const deadline = Date.now() + POLL_LIMIT
    const existing = initial?.batchId === id ? initial : null
    setState({ summary: existing, error: null, stopped: false })

    async function poll() {
      try {
        const summary = await api.batch(id, AbortSignal.any([controller.signal, AbortSignal.timeout(12_000)]))
        if (controller.signal.aborted) return
        const finished = terminalBatch(summary.status)
        const stopped = !finished && Date.now() + POLL_MS >= deadline
        setState({ summary, error: null, stopped })
        if (!finished && !stopped) timer = window.setTimeout(poll, POLL_MS)
      } catch (error) {
        if (!controller.signal.aborted) setState(current => ({ ...current, error, stopped: true }))
      }
    }

    if (id && (!existing || !terminalBatch(existing.status))) void poll()
    return () => { controller.abort(); window.clearTimeout(timer) }
  }, [id, initial, attempt])
  return { ...state, resume: () => setAttempt(value => value + 1) }
}
