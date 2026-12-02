import React, { useState } from 'react'
import { Link } from 'react-router-dom'
import { Check, CalendarCheck } from 'lucide-react'
import { plansApi } from '../../api/plans'
import { extractErrorMessage } from '../../api/client'
import { useLoader } from '../../hooks'
import { useToast } from '../../context/ToastContext'
import PageHeader from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import Badge from '../../components/ui/Badge'
import { LoadingState, ErrorState, EmptyState } from '../../components/ui/States'
import { CheckInModal } from '../../components/plans/TaskModals'
import { formatDay, hoursLabel } from '../../utils/format'

function Section({ title, tone, items, onCheck, empty }) {
  return (
    <Card>
      <h2 className="font-display font-semibold text-ink text-lg mb-2">{title}{items.length > 0 && <span className="text-ink-muted font-normal"> · {items.length}</span>}</h2>
      {items.length === 0 ? <p className="text-sm text-ink-muted mb-4">{empty}</p> : (
        <ul className="divide-y divide-border mb-4">
          {items.map((t) => (
            <li key={t.id} className="py-3 flex items-start gap-3">
              {t.status === 'TODO' && onCheck
                ? <button type="button" aria-label={`Check in: ${t.title}`} onClick={() => onCheck(t)} className="mt-0.5 w-6 h-6 shrink-0 rounded border border-border-strong hover:border-accent flex items-center justify-center" />
                : <span className="mt-0.5 w-6 h-6 shrink-0 rounded bg-match-high text-white flex items-center justify-center" aria-label="Done"><Check size={15} /></span>}
              <div className="min-w-0 flex-1">
                <p className={`font-medium ${t.status === 'DONE' ? 'text-ink-muted line-through' : 'text-ink'}`}>{t.title}{tone === 'low' && <Badge tone="low" className="ml-2">Late</Badge>}</p>
                {t.description && <p className="text-sm text-ink-muted mt-0.5 line-clamp-2">{t.description}</p>}
                <p className="text-xs text-ink-faint mt-1"><Link className="hover:text-accent" to={`/plans/${t.allocation_id}`}>{t.problem_title}</Link> · {formatDay(t.planned_date)} · {hoursLabel(t.estimated_hours)}</p>
              </div>
            </li>
          ))}
        </ul>
      )}
    </Card>
  )
}

export default function TodayPage() {
  const toast = useToast()
  const { data, error, loading, reload } = useLoader(() => plansApi.planner(7))
  const [task, setTask] = useState(null)
  if (loading) return <LoadingState />
  if (error) return <ErrorState message={error} onRetry={reload} />

  const save = async (payload) => {
    try { await plansApi.checkIn(task.allocation_id, task.id, payload); toast.success('Checked off'); setTask(null); reload() }
    catch (err) { toast.error(extractErrorMessage(err)); reload() }
  }
  const nothing = !data.attention.length && !data.overdue.length && !data.today_tasks.length && !data.upcoming.length
  return (
    <>
      <PageHeader title="Today" subtitle={`${formatDay(data.today)}. What you planned for today, what is late, and what is next. Only approved plans appear here.`} />
      {data.attention.length > 0 && (
        <Card>
          <h2 className="font-display font-semibold text-ink text-lg mb-2">Needs your attention</h2>
          <ul className="divide-y divide-border mb-4">
            {data.attention.map((a) => (
              <li key={a.allocation_id} className="py-3 flex items-center justify-between gap-3 flex-wrap">
                <div><p className="font-medium text-ink">{a.problem_title}</p><p className="text-sm text-ink-muted">{a.reason}</p></div>
                <Link to={`/plans/${a.allocation_id}`} className="text-sm font-semibold text-accent hover:text-accent-hover">Open the plan</Link>
              </li>
            ))}
          </ul>
        </Card>
      )}
      {nothing ? <Card><EmptyState icon={CalendarCheck} title="Nothing planned" description="Once you accept a project, write its plan here and send it for approval." /></Card> : (
        <>
          {data.overdue.length > 0 && <Section title="Late" tone="low" items={data.overdue} onCheck={setTask} empty="" />}
          <Section title="Today" items={data.today_tasks} onCheck={setTask} empty="Nothing is planned for today." />
          <Section title="Coming up this week" items={data.upcoming} empty="Nothing else in the next 7 days." />
        </>
      )}
      <CheckInModal open={!!task} task={task} onSave={save} onClose={() => setTask(null)} />
    </>
  )
}
