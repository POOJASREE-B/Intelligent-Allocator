import React, { useState } from 'react'
import { ChevronDown, ChevronUp, Clock, AlertTriangle } from 'lucide-react'
import { Card } from '../ui/Card'
import Avatar from '../ui/Avatar'
import Badge from '../ui/Badge'
import SuitabilityRing from '../ui/SuitabilityRing'
import LevelDots from '../skills/LevelDots'
import Reasons from './Reasons'
import FitStrip, { FitLegend } from './FitStrip'
import { REQUIREMENT_STATUS, ALLOCATION_STATUS } from '../../utils/enums'

function RequirementRow({ item }) {
  const meta = REQUIREMENT_STATUS[item.status] || REQUIREMENT_STATUS.missing
  return (
    <li className="flex items-center justify-between gap-3 py-1.5 text-sm">
      <div className="min-w-0">
        <span className="text-ink">{item.label}</span>
        <span className="text-xs text-ink-faint ml-2">{item.importance === 'MUST' ? 'must have' : 'nice to have'} · needs {item.required_level}/5</span>
        {item.via && item.status !== 'matched' && <p className="text-xs text-ink-muted">via {item.via}{item.level ? ` (${item.level}/5)` : ''}{item.relatedness ? ` · ${Math.round(item.relatedness * 100)}% related` : ''}</p>}
        {item.status === 'matched' && <p className="text-xs text-ink-muted flex items-center gap-2">has {item.level}/5 {item.corroborated ? '· backed by a document' : '· self-declared'}</p>}
      </div>
      <Badge tone={meta.tone}>{meta.label}</Badge>
    </li>
  )
}

/** One ranked candidate with the full explanation of the score. */
export default function MatchCard({ match, onAllocate, allocating, rank, onOpen, rankingKind }) {
  const [open, setOpen] = useState(false)
  const existing = match.existing_allocation_status ? ALLOCATION_STATUS[match.existing_allocation_status] : null
  const availability = match.availability
  return (
    <Card className="!p-0 overflow-hidden">
      <div className="p-5 flex items-start gap-4">
        {rank != null && <span className="font-display font-bold text-2xl leading-none text-ink-faint w-7 pt-0.5" style={{ fontStretch: '80%' }}><span className="sr-only">Rank </span>{rank}</span>}
        <Avatar name={match.full_name} size="md" />
        <div className="flex-1 min-w-0">
          <div className="flex items-start justify-between gap-3">
            <div className="min-w-0 flex-1">
              <button type="button" onClick={onOpen} className={`font-display font-semibold text-lg text-ink text-left ${onOpen ? 'hover:text-accent underline-offset-4 hover:underline' : 'cursor-default'}`}>{match.full_name}</button>
              {match.headline && <p className="text-sm text-ink-muted truncate">{match.headline}</p>}
              <p className="text-xs text-ink-faint mt-0.5">{[match.location, match.years_experience != null ? `${match.years_experience} yrs experience` : null].filter(Boolean).join(' · ')}</p>
            </div>
            <div className="shrink-0"><SuitabilityRing value={match.score} size={52} strokeWidth={5} /></div>
          </div>
          <FitStrip requirements={match.requirements} className="mt-4" />
          {match.missing_must.length > 0 && <p className="mt-2 text-xs text-match-low flex items-center gap-1"><AlertTriangle size={12} /> Missing must-have: {match.missing_must.join(', ')}</p>}
          <div className="flex items-center justify-between gap-3 mt-3 flex-wrap">
            <p className={`text-xs flex items-center gap-1.5 ${match.fits_hours ? 'text-match-high' : 'text-match-mid'}`}>
              <Clock size={13} /> {availability.available_hours} h/week free of {availability.weekly_capacity_hours}
              {!match.fits_hours && ' - not enough for this problem'}
              {match.starts_late && ` - free from ${availability.available_from}`}
            </p>
            <div className="flex items-center gap-2">
              <button type="button" onClick={() => setOpen((v) => !v)} className="text-xs text-ink-muted hover:text-ink flex items-center gap-1" aria-expanded={open}>
                Why this score {open ? <ChevronUp size={13} /> : <ChevronDown size={13} />}
              </button>
              {existing && <Badge tone={existing.tone}>{existing.label}</Badge>}
              {onAllocate && !existing && <button type="button" disabled={allocating || !match.fits_hours} onClick={() => onAllocate(match)}
                className="text-xs font-semibold px-4 py-1.5 rounded-full bg-accent text-accent-ink hover:bg-accent-hover disabled:opacity-50 disabled:cursor-not-allowed">Ask to join</button>}
            </div>
          </div>
        </div>
      </div>
      {open && (
        <div className="border-t border-border px-5 py-4 bg-surface-alt/50">
          {match.requirements.length > 0 && <FitLegend className="mb-2" />}
          {match.requirements.length > 0 && <ul className="divide-y divide-border">{match.requirements.map((item) => <RequirementRow key={item.label} item={item} />)}</ul>}
          <dl className="grid grid-cols-3 gap-3 mt-3 text-xs">
            <div><dt className="text-ink-faint">Skill coverage</dt><dd className="font-mono text-ink">{match.skill_score == null ? 'n/a' : `${Math.round(match.skill_score * 100)}%`}</dd></div>
            <div><dt className="text-ink-faint">Text similarity</dt><dd className="font-mono text-ink">{Math.round(match.text_score * 100)}%</dd></div>
            <div><dt className="text-ink-faint">Overall</dt><dd className="font-mono text-ink">{Math.round(match.score * 100)}%</dd></div>
          </dl>
          <Reasons reasons={match.reasons} kind={rankingKind} />
          {match.top_skills.length > 0 && (
            <div className="mt-3"><p className="text-xs text-ink-faint mb-1">Strongest skills</p>
              <div className="flex flex-wrap gap-x-4 gap-y-1">{match.top_skills.map((s) => <span key={s.label} className="text-xs text-ink-muted flex items-center gap-1.5">{s.label} <LevelDots level={s.level} showLabel={false} /></span>)}</div>
            </div>
          )}
          <p className="text-xs text-ink-faint mt-3">Overall is relative to the strongest candidate for this problem. The page How ranking works shows what the model was trained and validated on.</p>
        </div>
      )}
    </Card>
  )
}
