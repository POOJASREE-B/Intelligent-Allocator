import React from 'react'
import { levelLabel } from '../../utils/enums'

/** Five rising bars (like a signal meter), filled up to the level. */
export default function LevelDots({ level, showLabel = true }) {
  return (
    <span className="inline-flex items-center gap-2" title={`${levelLabel(level)} (${level}/5)`}>
      <span className="inline-flex items-end gap-[2px] h-3.5" aria-hidden="true">
        {[1, 2, 3, 4, 5].map((n) => <span key={n} className={`w-[3px] rounded-[1px] ${n <= level ? 'bg-accent' : 'bg-border-strong/40'}`} style={{ height: `${4 + n * 2}px` }} />)}
      </span>
      {showLabel && <span className="text-xs text-ink-muted">{levelLabel(level)}</span>}
    </span>
  )
}
