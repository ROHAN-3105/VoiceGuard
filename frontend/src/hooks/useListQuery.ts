import { useMemo } from 'react'
import type { FormEvent } from 'react'
import { useSearchParams } from 'react-router-dom'
import { auditModes, auditStatuses, severities } from '../types/api'
import type { AuditFilters } from '../types/api'

const oneOf = <T extends string>(value: string | null, options: readonly T[]) =>
  options.find(option => option === value)

const utc = (value: string | null) => {
  if (!value || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return undefined
  const from = new Date(value + 'T00:00:00Z')
  return Number.isNaN(from.getTime()) ? undefined : from.toISOString()
}

export function useListQuery(size = 15) {
  const [params, setParams] = useSearchParams()
  const paging = Number(params.get('page') ?? 0)
  const page = Number.isSafeInteger(paging) && paging >= 0 && paging * size <= 2_147_483_647 ? paging : 0
  const filters = useMemo<AuditFilters>(() => ({
    page, size,
    q: params.get('q') ?? undefined,
    callId: params.get('callId') ?? undefined,
    agentId: params.get('agentId') ?? undefined,
    policyId: params.get('policyId') ?? undefined,
    status: oneOf(params.get('status'), auditStatuses),
    severity: oneOf(params.get('severity'), severities),
    mode: oneOf(params.get('mode'), auditModes),
    sort: params.get('sort') === 'OLDEST' ? 'OLDEST' : 'NEWEST',
    from: utc(params.get('from')),
    to: utc(params.get('to')),
  }), [params, page, size])

  function apply(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const next = new URLSearchParams()
    for (const [key, value] of new FormData(event.currentTarget)) {
      if (typeof value === 'string' && value.trim()) next.set(key, value.trim())
    }
    setParams(next)
  }

  function changePage(value: number) {
    const next = new URLSearchParams(params)
    if (value > 0) next.set('page', String(value))
    else next.delete('page')
    setParams(next)
  }
  const draft = new URLSearchParams(params)
  draft.delete('page')
  return { params, filters, page, size, apply, changePage, clear: () => setParams({}), formKey: draft.toString() }
}
