import React from 'react'
// A figure with its name. Tone shows only through the number's colour; no icon chips.
export default function StatCard({ label, value, icon: Icon, trend, tone = 'default' }) {
  const valueTone = { default: 'text-ink', high: 'text-match-high', mid: 'text-match-mid', low: 'text-match-low' }[tone]
  return (
    <div className="border-l-2 border-border pl-4 py-1">
      <p className="text-sm text-ink-muted font-medium flex items-center gap-2">{Icon && <Icon size={15} aria-hidden="true" className="text-ink-faint" />}{label}</p>
      <p className={`mt-2 font-display font-bold text-4xl leading-none ${valueTone}`} style={{ fontStretch: '80%' }}>{value}</p>
      {trend && <p className="text-xs text-ink-faint mt-2">{trend}</p>}
    </div>
  )
}
