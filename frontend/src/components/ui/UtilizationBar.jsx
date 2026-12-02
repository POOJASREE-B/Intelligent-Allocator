import React from 'react'
export default function UtilizationBar({ percent, height = 10, showLabel = true }) {
  const clamped = Math.max(0, Math.min(100, percent ?? 0))
  const tone = clamped >= 90 ? 'bg-match-low' : clamped >= 70 ? 'bg-match-mid' : clamped >= 30 ? 'bg-accent' : 'bg-match-high'
  return (
    <div className="flex items-center gap-2.5 w-full">
      <div className="flex-1 bg-surface-alt rounded-full overflow-hidden" style={{ height }}><div className={`h-full rounded-full ${tone} transition-all duration-500`} style={{ width: `${clamped}%` }} /></div>
      {showLabel && <span className="font-mono text-xs font-semibold text-ink-muted w-9 text-right shrink-0">{clamped}%</span>}
    </div>
  )
}
