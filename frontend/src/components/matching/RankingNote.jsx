import React from 'react'
import { Info } from 'lucide-react'

/** One honest line about how the list below was ranked: learned model (with what it was validated on) or the fixed formula. */
export default function RankingNote({ model }) {
  if (!model) return null
  const learned = model.kind === 'learned'
  const cv = model.nested_cv_ndcg10 || {}
  const detail = learned
    ? `Ranked by a model learned from expert-judged job-to-CV matches${model.outcomes_used ? ` and ${model.outcomes_used} real accept/decline decisions` : ''}${cv.learned ? ` (cross-validated nDCG@10 ${cv.learned.toFixed(2)})` : ''}. Scores are relative to the strongest candidate.`
    : (model.detail || 'Ranked by a fixed formula over skill coverage and text similarity.')
  return <p className="text-xs text-ink-faint flex items-start gap-1.5" data-testid="ranking-note"><Info size={13} className="mt-0.5 shrink-0" />{detail}</p>
}
