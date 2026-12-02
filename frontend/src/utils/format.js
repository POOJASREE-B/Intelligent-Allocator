export function formatDate(value) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '—'
  return date.toLocaleDateString('en-US', { year: 'numeric', month: 'short', day: 'numeric' })
}
export function formatDateTime(value) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '—'
  return date.toLocaleString('en-US', { year: 'numeric', month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit' })
}
export function formatPercent(value, digits = 0) {
  if (value === null || value === undefined) return '—'
  return `${Number(value).toFixed(digits)}%`
}
export function formatScore(value0to1, digits = 0) {
  if (value0to1 === null || value0to1 === undefined) return '—'
  return `${(Number(value0to1) * 100).toFixed(digits)}%`
}
export function titleCase(value) {
  if (!value) return ''
  return value.toString().toLowerCase().split('_').map((w) => w.charAt(0).toUpperCase() + w.slice(1)).join(' ')
}
export function initials(fullName) {
  if (!fullName) return '?'
  const parts = fullName.trim().split(/\s+/)
  return parts.slice(0, 2).map((p) => p[0]?.toUpperCase()).join('')
}

/** The API sends UTC timestamps without a zone marker; read them as UTC so they show in the viewer's own time. */
export function utcDateTime(value) {
  if (!value) return '—'
  return formatDateTime(/(Z|[+-]\d\d:?\d\d)$/.test(value) ? value : `${value}Z`)
}

/** A calendar day sent as "2030-01-08". Read it as that day, never as midnight UTC, which would show the day before in some zones. */
export function formatDay(value, withWeekday = true) {
  if (!value) return 'No day yet'
  const [y, m, d] = value.split('-').map(Number)
  return new Date(y, m - 1, d).toLocaleDateString('en-US', { weekday: withWeekday ? 'short' : undefined, month: 'short', day: 'numeric' })
}
export const hoursLabel = (h) => `${Number(h).toFixed(2).replace(/\.?0+$/, '')} h`
export const localIsoDay = (date = new Date()) => `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
