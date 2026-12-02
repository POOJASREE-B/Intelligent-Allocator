export const PROBLEM_STATUS = {
  OPEN: { label: 'Open', tone: 'high' }, FILLED: { label: 'Team full', tone: 'accent' }, CLOSED: { label: 'Closed', tone: 'neutral' },
}
export const ALLOCATION_STATUS = {
  PROPOSED: { label: 'Awaiting reply', tone: 'mid' }, ACCEPTED: { label: 'Accepted', tone: 'high' }, DECLINED: { label: 'Declined', tone: 'low' },
  CANCELLED: { label: 'Cancelled', tone: 'neutral' }, COMPLETED: { label: 'Completed', tone: 'accent' },
}
export const DOCUMENT_KIND = {
  RESUME: 'Resume / CV', CERTIFICATE: 'Certificate', RESEARCH_PAPER: 'Research paper', PROOF: 'Proof of knowledge', OTHER: 'Other',
}
export const EVIDENCE = {
  PROOF_ATTACHED: { label: 'Proof attached', tone: 'high' },
  MENTIONED_IN_DOCUMENT: { label: 'Found in a document', tone: 'accent' },
  DECLARED: { label: 'Self-declared', tone: 'neutral' },
}
export const EXTRACTION = {
  OK: { label: 'Text read', tone: 'high' }, EMPTY: { label: 'No text found', tone: 'mid' },
  UNSUPPORTED: { label: 'Stored, not readable', tone: 'neutral' }, FAILED: { label: 'Could not read', tone: 'low' },
}
export const REQUIREMENT_STATUS = {
  matched: { label: 'Has it', tone: 'high' }, related: { label: 'Related skill', tone: 'accent' },
  below_level: { label: 'Below level', tone: 'mid' }, missing: { label: 'Missing', tone: 'low' },
}
export const LEVELS = [
  { value: 1, label: 'Novice' }, { value: 2, label: 'Beginner' }, { value: 3, label: 'Intermediate' }, { value: 4, label: 'Advanced' }, { value: 5, label: 'Expert' },
]
export const levelLabel = (level) => LEVELS.find((l) => l.value === level)?.label ?? String(level)

export const TONE_CLASSES = {
  high: 'bg-match-high/10 text-match-high border-match-high/20',
  mid: 'bg-match-mid/10 text-match-mid border-match-mid/20',
  low: 'bg-match-low/10 text-match-low border-match-low/20',
  neutral: 'bg-surface-alt text-ink-muted border-border',
  accent: 'bg-accent-light text-accent border-accent/20',
}
export function scoreTone(score0to1) {
  if (score0to1 >= 0.7) return 'high'
  if (score0to1 >= 0.4) return 'mid'
  return 'low'
}
export function scoreHex(score0to1) {
  const varName = score0to1 >= 0.7 ? '--color-match-high' : score0to1 >= 0.4 ? '--color-match-mid' : '--color-match-low'
  const rgb = getComputedStyle(document.documentElement).getPropertyValue(varName).trim()
  return rgb ? `rgb(${rgb.replace(/\s+/g, ',')})` : '#9AA0AE'
}

export const PLAN_STATUS = {
  DRAFT: { label: 'Draft', tone: 'neutral' }, SUBMITTED: { label: 'Waiting for approval', tone: 'mid' },
  APPROVED: { label: 'Approved', tone: 'high' }, CHANGES_REQUESTED: { label: 'Changes requested', tone: 'low' },
  COMPLETED: { label: 'Completed', tone: 'high' }, CANCELLED: { label: 'Cancelled', tone: 'neutral' },
  NOT_SUBMITTED: { label: 'No plan yet', tone: 'neutral' },
}

export const HEALTH = {
  NOT_STARTED: { label: 'Not started', tone: 'neutral' }, ON_TRACK: { label: 'On track', tone: 'high' }, AT_RISK: { label: 'At risk', tone: 'mid' },
  LATE: { label: 'Late', tone: 'low' }, DONE: { label: 'All done', tone: 'accent' },
}
