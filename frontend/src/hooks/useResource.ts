import { useCallback, useEffect, useState } from 'react'

export function useResource<T>(load: (signal: AbortSignal) => Promise<T>) {
  const [request, setRequest] = useState(0)
  const [state, setState] = useState<{ data: T | null; error: unknown; loading: boolean }>(
    { data: null, error: null, loading: true },
  )

  useEffect(() => {
    const controller = new AbortController()
    setState({ data: null, error: null, loading: true })
    load(controller.signal).then(
      data => { if (!controller.signal.aborted) setState({ data, error: null, loading: false }) },
      error => { if (!controller.signal.aborted) setState({ data: null, error, loading: false }) },
    )
    return () => controller.abort()
  }, [load, request])

  const reload = useCallback(() => setRequest(value => value + 1), [])
  return { ...state, reload }
}
