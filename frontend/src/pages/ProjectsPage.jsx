import React from 'react'
import { Link } from 'react-router-dom'
import { ListChecks } from 'lucide-react'
import { meApi } from '../api/me'
import { plansApi } from '../api/plans'
import { useAuth } from '../context/AuthContext'
import { useLoader } from '../hooks'
import PageHeader from '../components/ui/PageHeader'
import { Card } from '../components/ui/Card'
import Badge from '../components/ui/Badge'
import { LoadingState, ErrorState, EmptyState } from '../components/ui/States'
import { PLAN_STATUS, ALLOCATION_STATUS, HEALTH } from '../utils/enums'
import { formatDate } from '../utils/format'

function Progress({ percent }) {
  return <div className="h-1.5 w-28 bg-surface-alt rounded-full overflow-hidden" aria-hidden="true"><div className="h-full bg-accent" style={{ width: `${percent}%` }} /></div>
}

export default function ProjectsPage() {
  const { user } = useAuth()
  const employer = user.role === 'EMPLOYER'
  const { data, error, loading, reload } = useLoader(employer ? plansApi.overview : meApi.allocations, [employer])
  if (loading) return <LoadingState />
  if (error) return <ErrorState message={error} onRetry={reload} />

  const rows = employer
    ? data.items.map((i) => ({ id: i.allocation_id, title: i.problem_title, who: i.employee_name, status: PLAN_STATUS[i.plan_status] || PLAN_STATUS.DRAFT, done: i.tasks_done, total: i.tasks_total, percent: i.percent, overdue: i.overdue, health: HEALTH[i.health] }))
    : data.filter((a) => a.status === 'ACCEPTED' || a.status === 'COMPLETED').map((a) => ({ id: a.id, title: a.problem_title, who: a.company, status: ALLOCATION_STATUS[a.status], when: `${a.hours_per_week} h/week from ${formatDate(a.start_date)}` }))
  return (
    <>
      <PageHeader title={employer ? 'Project tracking' : 'Projects & plans'}
        subtitle={employer ? `${data.awaiting_review ? `${data.awaiting_review} plan${data.awaiting_review > 1 ? 's' : ''} waiting for your decision. ` : ''}Every running assignment, its plan and its progress.` : 'Each accepted project has a day-by-day plan that your employer approves.'} />
      <Card>
        {rows.length === 0 ? <EmptyState icon={ListChecks} title="No running projects" description={employer ? 'Plans appear here once someone accepts your request.' : 'Accept a request and its plan will be here.'} /> : (
          <ul className="divide-y divide-border -my-2">
            {rows.map((r) => (
              <li key={r.id} className="py-3.5 flex items-center justify-between gap-4 flex-wrap">
                <Link to={`/plans/${r.id}`} className="min-w-0 group">
                  <p className="font-medium text-ink group-hover:text-accent truncate">{r.title}</p>
                  <p className="text-sm text-ink-muted">{r.who}{r.when ? ` · ${r.when}` : ''}{r.total != null ? ` · ${r.done}/${r.total} tasks done` : ''}{r.overdue ? ` · ${r.overdue} overdue` : ''}</p>
                </Link>
                <div className="flex items-center gap-3">
                  {r.percent != null && <Progress percent={r.percent} />}
                  {r.health && r.health.label !== 'Not started' && <Badge tone={r.health.tone}>{r.health.label}</Badge>}
                  <Badge tone={r.status.tone}>{r.status.label}</Badge>
                </div>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </>
  )
}
