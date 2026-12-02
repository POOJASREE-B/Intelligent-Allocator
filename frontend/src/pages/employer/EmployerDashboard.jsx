import React from 'react'
import { Link } from 'react-router-dom'
import { FilePlus2, FolderKanban, Users, UserCheck, Inbox, Briefcase, ListChecks } from 'lucide-react'
import { employerApi } from '../../api/employer'
import { plansApi } from '../../api/plans'
import { useLoader } from '../../hooks'
import { useAuth } from '../../context/AuthContext'
import PageHeader from '../../components/ui/PageHeader'
import StatCard from '../../components/ui/StatCard'
import { Card, CardHeader } from '../../components/ui/Card'
import Badge from '../../components/ui/Badge'
import Button from '../../components/ui/Button'
import { LoadingState, ErrorState } from '../../components/ui/States'
import { PROBLEM_STATUS } from '../../utils/enums'

export default function EmployerDashboard() {
  const { user } = useAuth()
  const summary = useLoader(employerApi.summary)
  const problems = useLoader(employerApi.problems)
  const plans = useLoader(plansApi.overview)
  if (summary.loading || problems.loading) return <LoadingState />
  if (summary.error || problems.error) return <ErrorState message={summary.error || problems.error} onRetry={() => { summary.reload(); problems.reload() }} />
  const s = summary.data
  return (
    <>
      <PageHeader title={user.company || 'Dashboard'} subtitle="Describe a problem and the tech stack you want; the best-fitting available people appear immediately."
        action={<Link to="/problems/new"><Button icon={FilePlus2}>Post a problem</Button></Link>} />
      <div className="grid sm:grid-cols-2 xl:grid-cols-3 gap-4 mb-6">
        <StatCard label="Open problems" value={s.open_problems} icon={FolderKanban} />
        <StatCard label="People on the platform" value={s.employees_visible} icon={Users} />
        <StatCard label="With free hours now" value={s.employees_available_now} icon={UserCheck} tone="high" />
        <StatCard label="Awaiting an answer" value={s.pending_requests} icon={Inbox} tone={s.pending_requests ? 'mid' : 'default'} />
        <StatCard label="Active allocations" value={s.active_allocations} icon={Briefcase} tone="high" />
        <StatCard label="Completed" value={s.completed_allocations} icon={Briefcase} />
        <Link to="/plans" className="block"><StatCard label="Plans to review" value={plans.data?.awaiting_review ?? '–'} icon={ListChecks} tone={plans.data?.awaiting_review ? 'mid' : 'default'} /></Link>
      </div>
      <Card>
        <CardHeader title="Your problems" action={<Link to="/problems" className="text-sm font-medium text-accent hover:text-accent-hover">View all</Link>} />
        {problems.data.length === 0 ? <p className="text-sm text-ink-muted">Nothing posted yet. <Link className="text-accent font-medium" to="/problems/new">Post your first problem</Link>.</p> : (
          <ul className="divide-y divide-border -my-2">
            {problems.data.slice(0, 5).map((p) => (
              <li key={p.id} className="py-3 flex items-center justify-between gap-3">
                <Link to={`/problems/${p.id}`} className="min-w-0"><p className="font-medium text-ink truncate hover:text-accent">{p.title}</p><p className="text-xs text-ink-faint">{p.accepted}/{p.team_size} joined · {p.proposed} awaiting</p></Link>
                <Badge tone={PROBLEM_STATUS[p.status].tone}>{PROBLEM_STATUS[p.status].label}</Badge>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </>
  )
}
