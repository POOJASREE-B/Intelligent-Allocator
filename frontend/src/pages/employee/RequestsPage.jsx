import React, { useState } from 'react'
import { Link } from 'react-router-dom'
import { Check, X, Inbox } from 'lucide-react'
import { meApi } from '../../api/me'
import { extractErrorMessage } from '../../api/client'
import { useLoader } from '../../hooks'
import { useToast } from '../../context/ToastContext'
import PageHeader from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import Badge from '../../components/ui/Badge'
import Button from '../../components/ui/Button'
import { EmptyState, LoadingState, ErrorState } from '../../components/ui/States'
import { ALLOCATION_STATUS } from '../../utils/enums'
import { formatDate, formatScore } from '../../utils/format'

export default function RequestsPage() {
  const toast = useToast()
  const { data, error, loading, reload } = useLoader(meApi.allocations)
  const [busyId, setBusyId] = useState(null)

  const respond = async (item, accept) => {
    setBusyId(item.id)
    try { await meApi.respond(item.id, accept); toast.success(accept ? 'You joined the team' : 'Request declined'); reload() }
    catch (err) { toast.error(extractErrorMessage(err)); reload() } finally { setBusyId(null) }
  }
  if (loading) return <LoadingState />
  if (error) return <ErrorState message={error} onRetry={reload} />
  const waiting = data.filter((a) => a.status === 'PROPOSED')
  const others = data.filter((a) => a.status !== 'PROPOSED')

  const card = (item) => (
    <Card key={item.id}>
      <div className="flex items-start justify-between gap-4 flex-wrap">
        <div className="min-w-0">
          <h3 className="font-display font-semibold text-ink">{item.problem_title}</h3>
          <p className="text-sm text-ink-muted">{item.company}</p>
        </div>
        <Badge tone={ALLOCATION_STATUS[item.status].tone}>{ALLOCATION_STATUS[item.status].label}</Badge>
      </div>
      {item.problem_description && <p className="text-sm text-ink-muted mt-3 whitespace-pre-line line-clamp-6">{item.problem_description}</p>}
      <p className="text-xs text-ink-faint mt-3">{item.hours_per_week} h/week · from {formatDate(item.start_date)}{item.end_date ? ` to ${formatDate(item.end_date)}` : ''}{item.match_score != null ? ` · fit ${formatScore(item.match_score)}` : ''}</p>
      {(item.status === 'ACCEPTED' || item.status === 'COMPLETED') && <Link to={`/plans/${item.id}`} className="inline-block mt-3 text-sm font-semibold text-accent hover:text-accent-hover">Open the plan and check-ins</Link>}
      {item.status === 'PROPOSED' && (
        <div className="flex gap-2 mt-4">
          <Button icon={Check} loading={busyId === item.id} onClick={() => respond(item, true)}>Accept</Button>
          <Button variant="secondary" icon={X} disabled={busyId === item.id} onClick={() => respond(item, false)}>Decline</Button>
        </div>
      )}
    </Card>
  )

  return (
    <>
      <PageHeader title="Requests" subtitle="Employers ask you to join a problem. Accepting commits your hours, gives you a ready plan, and lets the employer see your contact email." />
      {data.length === 0 ? <Card><EmptyState icon={Inbox} title="No requests yet" description="Complete your skills and documents so employers can find you." /></Card> : (
        <div className="flex flex-col gap-4">
          {waiting.length > 0 && <h2 className="font-display font-semibold text-ink">Waiting for your answer</h2>}
          {waiting.map(card)}
          {others.length > 0 && <h2 className="font-display font-semibold text-ink mt-2">History</h2>}
          {others.map(card)}
        </div>
      )}
    </>
  )
}
