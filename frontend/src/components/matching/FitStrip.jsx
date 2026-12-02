import React from 'react'

/**
 * The fit strip: one outlined slot per requirement of a posting, like tool outlines on a shadow board.
 *   fill height  = the person's level (1-5), darker for higher levels
 *   hatched fill = no direct match, but a related skill covers part of it
 *   dashed slot  = missing
 *   bold outline = must have (thin = nice to have)
 *   tick         = the level the posting asks for
 * Everything is drawn from the match explanation the API returns; nothing here is a score of its own.
 */
const SHADE = [0, 0.3, 0.45, 0.6, 0.8, 1]
const RELATED_FILL = 'rgb(var(--color-accent) / 0.28)'   // flat and lighter than a direct match; no pattern

export function describeSlot(item) {
  const need = `${item.importance === 'MUST' ? 'must have' : 'nice to have'}, needs ${item.required_level} of 5`
  if (item.status === 'matched') return `${item.label}: has it at ${item.level} of 5 (${need})`
  if (item.status === 'below_level') return `${item.label}: has it at ${item.level} of 5, below the level asked (${need})`
  if (item.status === 'related') return `${item.label}: no direct match, related skill${item.via ? ` ${item.via}` : ''} (${need})`
  return `${item.label}: missing (${need})`
}

export function Slot({ item, delay = 0, width = '4.5rem', height = '3.25rem' }) {
  const missing = item.status === 'missing'
  const filled = item.status === 'matched' || item.status === 'below_level' || item.status === 'related'
  const must = item.importance === 'MUST'
  const level = item.status === 'related' ? (item.level ?? 0) : item.status === 'missing' ? 0 : (item.level ?? 0)
  const fillHeight = `${Math.max(0, Math.min(5, level)) * 20}%`
  const tick = `${Math.max(0, Math.min(5, item.required_level ?? 0)) * 20}%`
  const gap = missing || item.status === 'below_level'
  return (
    <div aria-hidden="true" className={`relative overflow-visible rounded-slot ${missing ? 'border border-dashed border-match-low bg-match-low/5' : `${must ? 'border-[1.5px] border-ink-muted' : 'border border-border-strong'} bg-surface`}`}
      style={{ width, height }}>
      <div className="absolute inset-0 overflow-hidden rounded-[2px]">
        {filled && (
          <div className="slot-fill absolute inset-x-0 bottom-0" style={{ height: fillHeight, '--delay': `${delay}s`,
            background: item.status === 'related' ? RELATED_FILL : `rgb(var(--color-accent) / ${SHADE[Math.round(level)] ?? 1})` }} />
        )}
      </div>
      {item.required_level > 0 && (
        <div className={`absolute -inset-x-[3px] h-0 border-t-2 ${gap ? 'border-match-low' : 'border-ink'}`} style={{ bottom: tick }} />
      )}
    </div>
  )
}

export default function FitStrip({ requirements, labels = true, slotWidth, slotHeight, animate = true, className = '' }) {
  if (!requirements || requirements.length === 0) return null
  return (
    <ul className={`flex flex-wrap gap-x-3 gap-y-3 ${className}`} aria-label="How well this person covers each requirement">
      {requirements.map((item, index) => (
        <li key={item.label} className="min-w-0" style={{ width: slotWidth || '4rem' }} title={describeSlot(item)}>
          <Slot item={item} delay={animate ? 0.05 * index : 0} width="100%" height={slotHeight} />
          <span className="sr-only">{describeSlot(item)}</span>
          {labels && <span aria-hidden="true" className={`mt-1.5 block text-xs leading-tight line-clamp-2 break-words ${item.status === 'missing' ? 'text-match-low' : 'text-ink-muted'}`}>{item.label}</span>}
        </li>
      ))}
    </ul>
  )
}

export function FitLegend({ className = '' }) {
  const swatch = 'inline-block h-3 w-4 rounded-slot border align-[-1px] mr-1.5'
  return (
    <p className={`text-xs text-ink-muted flex flex-wrap items-center gap-x-4 gap-y-1 ${className}`}>
      <span><span className={`${swatch} border-border bg-accent/60`} />fill is their level</span>
      <span><span className={swatch} style={{ background: RELATED_FILL, borderColor: 'rgb(var(--color-border))' }} />related skill</span>
      <span><span className={`${swatch} border-dashed border-match-low`} />missing</span>
      <span><span className="inline-block w-4 border-t-2 border-ink mr-1.5 align-middle" />level asked</span>
    </p>
  )
}
