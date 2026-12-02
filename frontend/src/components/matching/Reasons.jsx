import React from 'react'

/** The factors that decided one person's position, with the numbers behind them. Bars are scaled within the list. */
export default function Reasons({ reasons, kind }) {
  if (!reasons || reasons.length === 0) return null
  const largest = Math.max(...reasons.map((r) => Math.abs(r.contribution)), 1e-9)
  const learned = kind === 'learned'
  return (
    <div className="mt-4" data-testid="reasons">
      <p className="text-xs text-ink-faint mb-2">{learned ? 'What moved this person up or down (relative to an average CV the model was trained on)' : 'How the score is made up'}</p>
      <ul className="space-y-1.5">
        {reasons.map((r) => {
          const up = r.contribution >= 0
          return (
            <li key={r.feature} className="text-xs">
              <div className="flex items-baseline justify-between gap-3">
                <span className="text-ink-muted">{r.label}</span>
                <span className="font-mono text-ink whitespace-nowrap">
                  {Math.round(r.value * 100)}%{r.typical != null && <span className="text-ink-faint"> (typical {Math.round(r.typical * 100)}%)</span>}
                </span>
              </div>
              <div className="h-1.5 rounded-full bg-border mt-1 overflow-hidden" role="img" aria-label={`${up ? 'raises' : 'lowers'} the ranking by ${Math.abs(r.contribution).toFixed(2)}`}>
                <div className={`h-full rounded-full ${up ? 'bg-match-high' : 'bg-match-low'}`} style={{ width: `${Math.max(4, (Math.abs(r.contribution) / largest) * 100)}%` }} />
              </div>
            </li>
          )
        })}
      </ul>
    </div>
  )
}
