import React, { useState } from 'react'
import { ExternalLink } from 'lucide-react'
import { Card, CardHeader } from '../ui/Card'
import Badge from '../ui/Badge'
import Button from '../ui/Button'

const PRIORITY = { MUST: ['Must', 'low'], SHOULD: ['Should', 'mid'], COULD: ['Could', 'default'], WONT: ["Won't", 'default'], ESSENTIAL: ['Core', 'default'] }
const hours = (h) => `${Number.isInteger(h) ? h : h.toFixed(2).replace(/0$/, '')} h`

/** The step-by-step way of doing the project, with hours, "done when" lines and reference links. Shown while posting a problem and on the problem page. */
export default function BlueprintPanel({ blueprint, currentHoursPerWeek, onUseRecommended }) {
  const [open, setOpen] = useState('')
  if (!blueprint) return null
  const differs = onUseRecommended && currentHoursPerWeek !== blueprint.recommended_hours_per_week
  return (
    <Card className="flex flex-col gap-4" aria-label="Project blueprint">
      <CardHeader title="Step-by-step plan for this project"
        subtitle={`About ${hours(blueprint.total_hours)} of work in total. Recommended: ${blueprint.recommended_hours_per_week} h a week each for ${blueprint.recommended_weeks} week${blueprint.recommended_weeks === 1 ? '' : 's'}.`}
        action={differs ? <Button type="button" size="sm" variant="secondary" onClick={() => onUseRecommended(blueprint.recommended_hours_per_week)}>Use {blueprint.recommended_hours_per_week} h / week</Button> : null} />
      {!blueprint.fits_window && <div role="alert" className="bg-match-low/10 border border-match-low/20 text-match-low text-sm rounded-lg px-3 py-2">These dates are too short for the work: it needs more than a person can sustain in a week. Lengthen the dates, cut features or add people.</div>}
      <p className="text-sm text-ink"><span className="font-medium">{blueprint.archetype}</span></p>
      {blueprint.features?.length > 0 && (
        <div>
          <h4 className="text-sm font-medium text-ink mb-1">Features, in build order</h4>
          <ol className="list-decimal pl-5 text-sm flex flex-col gap-1">
            {blueprint.features.map((f) => (
              <li key={f.title} className={f.included ? 'text-ink' : 'text-ink-faint'}>
                <Badge tone={(PRIORITY[f.priority] || PRIORITY.MUST)[1]} className="mr-2">{(PRIORITY[f.priority] || PRIORITY.MUST)[0]}</Badge>
                {f.title} <span className="text-ink-muted">· {hours(f.hours)}{f.risky ? ' · risky, proved first' : ''}</span>
                {f.depends_on?.length > 0 && <span className="block text-xs text-ink-muted">After: {f.depends_on.join('; ')}</span>}
                {!f.included && <span className="block text-xs text-ink-muted">{f.note || 'Not in this plan'}</span>}
                {f.included && f.note && <span className="block text-xs text-ink-muted">{f.note}</span>}
              </li>
            ))}
          </ol>
        </div>
      )}
      <ul className="text-sm text-ink-muted list-disc pl-5">{blueprint.notes.map((n) => <li key={n}>{n}</li>)}</ul>
      <ol className="flex flex-col gap-3">
        {blueprint.phases.map((ph) => (
          <li key={ph.key} className="border border-border rounded-lg">
            <button type="button" className="w-full text-left px-3 py-2 flex items-center justify-between gap-3" aria-expanded={open === ph.key} onClick={() => setOpen(open === ph.key ? '' : ph.key)}>
              <span><span className="font-medium text-ink">{ph.name}</span><span className="block text-xs text-ink-muted">{ph.goal}</span></span>
              <Badge tone="default">{hours(ph.hours)}</Badge>
            </button>
            {open === ph.key && (
              <ul className="px-3 pb-3 flex flex-col gap-3">
                {ph.steps.map((s) => (
                  <li key={s.id} className="text-sm">
                    <p className="text-ink font-medium"><Badge tone={(PRIORITY[s.priority] || PRIORITY.MUST)[1]} className="mr-2">{(PRIORITY[s.priority] || PRIORITY.MUST)[0]}</Badge>{s.title} <span className="text-ink-muted font-normal">· {hours(s.hours)}</span></p>
                    <p className="text-ink-muted">{s.description}</p>
                    <p className="text-xs text-ink-faint">Done when: {s.done_when}</p>
                    {s.sources.length > 0 && <p className="text-xs mt-1 flex flex-wrap gap-x-3 gap-y-1">{s.sources.map((r) => <a key={r.url} href={r.url} target="_blank" rel="noopener noreferrer" className="text-accent underline inline-flex items-center gap-1" title={r.why}>{r.title}<ExternalLink size={11} aria-hidden="true" /></a>)}</p>}
                  </li>
                ))}
              </ul>
            )}
          </li>
        ))}
      </ol>
      <p className="text-xs text-ink-faint">{blueprint.basis}</p>
    </Card>
  )
}
