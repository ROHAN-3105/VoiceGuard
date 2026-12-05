import { act, renderHook } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { useBatchStatus } from '../hooks/useBatchStatus'

const id = 'sample-batch'
const response = (status: string, progressPercentage: number) => new Response(
  JSON.stringify({ batchId: id, status, progressPercentage }), {
    headers: { 'Content-Type': 'application/json' },
  },
)

afterEach(() => { vi.useRealTimers() })

it('uses the server progress and stops polling on completion', async () => {
  vi.useFakeTimers()
  const fetch = vi.fn().mockResolvedValueOnce(response('RUNNING', 60))
    .mockResolvedValueOnce(response('COMPLETED', 100))
  vi.stubGlobal('fetch', fetch)
  const { result } = renderHook(() => useBatchStatus(id, null))
  await act(async () => { await vi.advanceTimersByTimeAsync(0) })
  expect(result.current.summary?.progressPercentage).toBe(60)
  await act(async () => { await vi.advanceTimersByTimeAsync(2000) })
  expect(result.current.summary?.status).toBe('COMPLETED')
  await act(async () => { await vi.advanceTimersByTimeAsync(20_000) })
  expect(fetch).toHaveBeenCalledTimes(2)
})

it('clears the polling timer when the page unmounts', async () => {
  vi.useFakeTimers()
  const fetch = vi.fn().mockResolvedValue(response('RUNNING', 25))
  vi.stubGlobal('fetch', fetch)
  const { unmount } = renderHook(() => useBatchStatus(id, null))
  await act(async () => { await vi.advanceTimersByTimeAsync(0) })
  unmount()
  await vi.advanceTimersByTimeAsync(20_000)
  expect(fetch).toHaveBeenCalledTimes(1)
})
