import React from 'react'
import { scoreTone } from '../../utils/enums'

/** The overall score as a plate: a big number and a thin meter. (Kept under its old name so callers and tests stay valid.) */
const TEXT = { high: 'text-match-high', mid: 'text-match-mid', low: 'text-match-low' }
const BAR = { high: 'bg-match-high', mid: 'bg-match-mid', low: 'bg-match-low' }

export default function SuitabilityRing({ value, size = 64, label, showValue = true }) {
  const clamped = Math.max(0, Math.min(1, value ?? 0))
  const tone = scoreTone(clamped)
  const big = size >= 56
  return (
    <div className="inline-flex flex-col items-end gap-1" role="img" aria-label={`Score ${Math.round(clamped * 100)} out of 100`}>
      {showValue && <span className={`font-display font-bold leading-none ${big ? 'text-3xl' : 'text-xl'} ${TEXT[tone]}`} style={{ fontStretch: '80%' }}>{Math.round(clamped * 100)}</span>}
      <span className="block h-[3px] w-12 rounded-full bg-border overflow-hidden"><span className={`block h-full rounded-full ${BAR[tone]}`} style={{ width: `${clamped * 100}%` }} /></span>
      {label && <span className="text-xs text-ink-muted font-medium text-right leading-tight">{label}</span>}
    </div>
  )
}
