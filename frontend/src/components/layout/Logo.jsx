import React from 'react'

/** The mark is three slots on a board: two filled, one still open. */
export function LogoMark({ size = 28 }) {
  return (
    <svg width={size} height={size} viewBox="0 0 28 28" aria-hidden="true" className="shrink-0">
      <rect x="1.5" y="9" width="7" height="17.5" rx="1.5" fill="rgb(var(--color-accent))" />
      <rect x="10.5" y="3" width="7" height="23.5" rx="1.5" fill="rgb(var(--color-accent))" opacity="0.55" />
      <rect x="19.5" y="1.75" width="7" height="24.75" rx="1.5" fill="none" stroke="rgb(var(--color-ink))" strokeWidth="1.5" strokeDasharray="3 2.5" />
    </svg>
  )
}

export default function Logo({ className = '' }) {
  return (
    <span className={`inline-flex items-center gap-2.5 ${className}`}>
      <LogoMark />
      <span className="font-display font-bold text-lg leading-none text-ink" style={{ fontStretch: '82%' }}>Intelligent<br />Allocator</span>
    </span>
  )
}
