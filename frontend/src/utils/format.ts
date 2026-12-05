const numbers = new Intl.NumberFormat('en', { maximumFractionDigits: 2 })
const dateTime = new Intl.DateTimeFormat('en', { dateStyle: 'medium', timeStyle: 'short' })
const utcDay = new Intl.DateTimeFormat('en', { month: 'short', day: 'numeric', timeZone: 'UTC' })

export const number = (value: number) => numbers.format(value)
export const percent = (value: number | null) => value === null ? '—' : number(value * 100) + '%'
export const milliseconds = (value: number | null) => value === null ? '—' : number(value) + ' ms'
export const date = (value: string) => dateTime.format(new Date(value))
export const day = (value: string) => utcDay.format(new Date(value))

export function readable(value: string) {
  return value.toLowerCase().replaceAll('_', ' ').replace(/^./, char => char.toUpperCase()).replace(/\bai\b/g, 'AI')
}

export function localDateInput(now = new Date()) {
  const local = new Date(now.getTime() - now.getTimezoneOffset() * 60_000)
  return local.toISOString().slice(0, 16)
}

export function utcRange(days: number, now = new Date()) {
  const to = Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate() + 1)
  return { from: new Date(to - days * 86_400_000).toISOString(), to: new Date(to).toISOString() }
}
