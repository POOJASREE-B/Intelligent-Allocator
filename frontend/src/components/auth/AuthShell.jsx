import React from 'react'
import Logo from '../layout/Logo'
import { Slot, FitLegend } from '../matching/FitStrip'

// An illustration of the idea, not data: a posting is a row of outlines and each candidate fills some of them.
const POSTING = [
  { label: 'Python', importance: 'MUST', required_level: 3 },
  { label: 'PostgreSQL', importance: 'MUST', required_level: 3 },
  { label: 'Docker', importance: 'NICE', required_level: 2 },
  { label: 'Kubernetes', importance: 'NICE', required_level: 2 },
]
const CANDIDATES = [
  { name: 'Candidate A', fills: [['matched', 4], ['matched', 3], ['matched', 2], ['missing', 0]] },
  { name: 'Candidate B', fills: [['matched', 5], ['related', 3], ['below_level', 1], ['matched', 2]] },
  { name: 'Candidate C', fills: [['below_level', 2], ['missing', 0], ['matched', 3], ['related', 2]] },
]
const COLS = { gridTemplateColumns: '6.5rem repeat(4, 4.75rem)' }

function ExampleBoard() {
  return (
    <figure className="w-fit max-w-full" aria-label="Example of how candidates fill a posting's requirements">
      <figcaption className="text-sm text-ink-muted mb-4">Example posting: <span className="text-ink font-semibold">Payments API migration</span></figcaption>
      <div className="grid items-end gap-x-3 gap-y-3" style={COLS} aria-hidden="true">
        <span />
        {POSTING.map((item) => <span key={item.label} className="text-xs text-ink-muted leading-tight break-words">{item.label}</span>)}
        <span className="text-xs text-ink-faint self-center">Needs</span>
        {POSTING.map((item) => <Slot key={item.label} item={{ ...item, status: 'open' }} width="100%" height="3.25rem" />)}
        {CANDIDATES.map((candidate, row) => (
          <React.Fragment key={candidate.name}>
            <span className="text-sm font-medium text-ink self-center">{candidate.name}</span>
            {POSTING.map((item, col) => {
              const [status, level] = candidate.fills[col]
              return <Slot key={item.label} item={{ ...item, status, level }} width="100%" height="3.25rem" delay={0.25 + row * 0.18 + col * 0.06} />
            })}
          </React.Fragment>
        ))}
      </div>
      <FitLegend className="mt-5 max-w-[26rem]" />
    </figure>
  )
}

/** Sign-in and register share this frame: the idea on the left, the form on the right. */
export default function AuthShell({ children }) {
  return (
    <div className="min-h-screen grid lg:grid-cols-[minmax(0,1.15fr)_minmax(0,1fr)]">
      <aside className="hidden lg:flex flex-col justify-between border-r border-border bg-surface-alt/60 px-14 py-10 gap-8">
        <Logo />
        <div>
          <h2 className="font-display text-5xl leading-[1.04] text-ink max-w-[15ch]" style={{ fontWeight: 700 }}>Post the problem. See who fits, and why.</h2>
          <p className="mt-5 text-ink-muted max-w-[44ch]">Describe the work and the stack. Every candidate is ranked with the reasons shown: which skills they cover, which are missing, and how sure we are.</p>
          <div className="mt-8"><ExampleBoard /></div>
        </div>
        <p className="text-xs text-ink-muted max-w-[60ch]">Skills come from ESCO and O*NET. The ranking model is validated on TalentCLEF expert judgements, and the page “How ranking works” shows the evidence.</p>
      </aside>
      <main className="flex items-center justify-center px-5 py-10">
        <div className="w-full max-w-[26rem]">
          <div className="lg:hidden mb-8"><Logo /></div>
          {children}
        </div>
      </main>
    </div>
  )
}
