import React from 'react'
import { employerApi } from '../../api/employer'
import { useLoader } from '../../hooks'
import PageHeader from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import Badge from '../../components/ui/Badge'
import { LoadingState, ErrorState } from '../../components/ui/States'

const num = (v) => (v == null ? 'n/a' : v.toFixed(3))

/** What the learned layer has done so far: waiting for decisions, tested and not adopted, or adopted. */
function LearningStatus({ learning }) {
  if (!learning) return null
  const report = learning.report
  if (learning.status === 'waiting_for_outcomes' || learning.status === 'ready_to_train') {
    return (
      <p className="text-xs text-ink-muted mt-3">
        Learning from real decisions: {learning.outcomes} of the {learning.needed} accept / decline answers needed before a model is even tried.
        {learning.status === 'ready_to_train' ? ' Enough exist now; a model is tried automatically after the next answers.' : ''}
      </p>
    )
  }
  return (
    <div className="mt-3 text-xs text-ink-muted space-y-1">
      <p>
        Last tried on {learning.outcomes_used} real decisions: <span className="text-ink">{report?.decision || (learning.status === 'adopted' ? 'adopted' : 'not adopted')}</span>.
      </p>
      {report?.cv_log_loss && (
        <p>
          Held-out log-loss {num(report.cv_log_loss.model)} against {num(report.cv_log_loss.no_information_baseline)} for guessing the accept rate; held-out AUC {num(report.cv_auc?.model)} against {num(report.cv_auc?.design_priors)} for the fixed weights ({report.folds}-fold cross-validation).
        </p>
      )}
    </div>
  )
}

/** The ranking model's card: what ranks people, what it was validated on and what it cannot tell you. */
export default function RankingModelPage() {
  const card = useLoader(employerApi.rankingModel)
  if (card.loading) return <LoadingState label="Loading the ranking model…" />
  if (card.error) return <ErrorState message={card.error} onRetry={card.reload} />
  const m = card.data
  const learned = m.kind === 'learned'
  const fromOutcomes = learned && m.source === 'allocation outcomes'
  const cv = m.nested_cv_ndcg10 || {}
  const diff = m.training?.learned_minus_formula
  const features = Object.entries(m.features || {}).sort((a, b) => Math.abs(b[1].weight) - Math.abs(a[1].weight))
  const widest = Math.max(...features.map(([, f]) => Math.abs(f.weight)), 1e-9)
  return (
    <>
      <PageHeader title="How ranking works" subtitle="What decides the order of people, the evidence behind it, and where it can be wrong." />
      <div className="grid grid-cols-1 xl:grid-cols-2 gap-6">
        <Card>
          <div className="flex items-center gap-2 mb-2"><h2 className="font-display font-semibold text-ink">Ranker in use</h2><Badge tone={learned ? 'high' : 'mid'}>{learned ? 'Learned model' : 'Fixed formula'}</Badge></div>
          <p className="text-sm text-ink-muted">{fromOutcomes
            ? `Weights learned from ${m.outcomes_used ?? '?'} real accept / decline decisions, over the same 15 measurements as the fixed formula. It replaced the fixed weights only because it passed validation on held-out decisions.`
            : learned
              ? `A logistic regression learned from ${m.training?.rows?.toLocaleString() ?? '?'} job-posting / CV pairs with expert relevance judgements${m.outcomes_used ? `, refined with ${m.outcomes_used} real accept / decline decisions` : ''}.`
              : m.detail}</p>
          <p className="text-xs text-ink-faint mt-3">{m.selection_rule}</p>
          {learned && !fromOutcomes && (
            <dl className="grid grid-cols-3 gap-3 mt-4 text-sm">
              {[['Learned', cv.learned], ['Fixed formula', cv.fixed_formula], ['Text only', cv.text_only]].map(([label, value]) => (
                <div key={label}><dt className="text-xs text-ink-faint">{label}</dt><dd className="font-mono text-ink text-lg">{num(value)}</dd></div>
              ))}
            </dl>
          )}
          {learned && !fromOutcomes && <p className="text-xs text-ink-faint mt-1">nDCG@10, nested leave-one-query-out over {m.training?.queries} postings. The held-out posting never influenced the weights or the settings.</p>}
          {diff && <p className="text-xs text-ink-muted mt-3">Learned minus formula: {diff.mean >= 0 ? '+' : ''}{diff.mean.toFixed(4)} (standard error {diff.standard_error.toFixed(4)}).</p>}
          <LearningStatus learning={m.learning} />
        </Card>
        <Card>
          <h2 className="font-display font-semibold text-ink mb-3">What it weighs</h2>
          {features.length === 0 ? <p className="text-sm text-ink-muted">{m.weights ? 'The weights of the fixed formula are listed on this page once the recommender service answers.' : 'The fixed formula weighs skill coverage 0.2 and text similarity 0.8.'}</p> : (
            <ul className="space-y-2.5">
              {features.map(([name, f]) => (
                <li key={name}>
                  <div className="flex items-baseline justify-between gap-3 text-sm"><span className="text-ink">{m.feature_labels?.[name] || name}</span><span className="font-mono text-xs text-ink-muted">{f.weight >= 0 ? '+' : ''}{f.weight.toFixed(3)}</span></div>
                  <div className="h-1.5 rounded-full bg-border mt-1 overflow-hidden"><div className={`h-full rounded-full ${f.weight >= 0 ? 'bg-match-high' : 'bg-match-low'}`} style={{ width: `${Math.max(2, (Math.abs(f.weight) / widest) * 100)}%` }} /></div>
                </li>
              ))}
            </ul>
          )}
          <p className="text-xs text-ink-faint mt-3">{learned
            ? 'Weights are per standard deviation of each measurement, so they can be compared. A weight of 0 means the data so far gives no reason to use that measurement.'
            : 'Fixed design weights, not learned from data. The positive weights add up to 1 and the negative ones are penalties; the score is the weighted sum, limited to 0 to 1.'}</p>
        </Card>
        <Card className="xl:col-span-2">
          <h2 className="font-display font-semibold text-ink mb-3">Limits you should know about</h2>
          <ul className="list-disc pl-5 space-y-1.5 text-sm text-ink-muted">{(m.caveats || []).map((c) => <li key={c}>{c}</li>)}</ul>
        </Card>
      </div>
    </>
  )
}
