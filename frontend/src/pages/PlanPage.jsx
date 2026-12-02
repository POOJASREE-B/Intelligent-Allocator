import React, { useCallback, useEffect, useState } from 'react'
import { useParams } from 'react-router-dom'
import { Plus, Pencil, Trash2, Check, Download, CalendarClock, Send, ThumbsUp, MessageSquareWarning, Flag, MessageCircle } from 'lucide-react'
import { plansApi } from '../api/plans'
import { extractErrorMessage } from '../api/client'
import { useToast } from '../context/ToastContext'
import PageHeader from '../components/ui/PageHeader'
import { Card } from '../components/ui/Card'
import StatCard from '../components/ui/StatCard'
import Badge from '../components/ui/Badge'
import Button from '../components/ui/Button'
import ConfirmModal from '../components/ui/ConfirmModal'
import { LoadingState, ErrorState, EmptyState } from '../components/ui/States'
import { TaskModal, ExtraWorkModal, CheckInModal, ReviewModal, CommentsModal } from '../components/plans/TaskModals'
import WeeklyGoals from '../components/plans/WeeklyGoals'
import PlanHistory from '../components/plans/PlanHistory'
import { PLAN_STATUS, HEALTH } from '../utils/enums'
import { formatDay, formatDate, utcDateTime, hoursLabel } from '../utils/format'

const BANNERS = {
  employee: {
    DRAFT: 'Write the plan, then send it for approval. Check-ins open once the employer approves it.',
    SUBMITTED: 'Your plan is with the employer. You can still check off work that was already approved.',
    APPROVED: 'Your plan is ready. Check tasks off as you finish them. If you change it, the employer approves the new version; extra work is added with "Add extra work".',
    CHANGES_REQUESTED: 'The employer asked for changes. Adjust the plan and send it again.',
    COMPLETED: 'This project is completed. The plan is closed and kept as a record.',
    CANCELLED: 'This allocation was cancelled. The plan is closed and kept as a record.',
  },
  employer: {
    SUBMITTED: 'This plan is waiting for your decision.',
    APPROVED: 'This plan is active. You can add, change or remove tasks yourself. Progress comes from the employee\'s check-ins.',
    CHANGES_REQUESTED: 'You asked for changes. The employee is revising the plan.',
    DRAFT: 'The employee is revising the plan; the version you approved stays valid until they send a new one.',
    COMPLETED: 'You completed this project. The plan is closed and kept as a record.',
    CANCELLED: 'You cancelled this allocation. The plan is closed and kept as a record.',
  },
}

function groupByDay(tasks) {
  const groups = []
  for (const t of tasks) {
    const key = t.planned_date || ''
    let g = groups.find((x) => x.key === key)
    if (!g) { g = { key, tasks: [] }; groups.push(g) }
    g.tasks.push(t)
  }
  return groups
}

export default function PlanPage() {
  const { id } = useParams()
  const toast = useToast()
  const [plan, setPlan] = useState(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [taskModal, setTaskModal] = useState({ open: false, task: null })
  const [extraOpen, setExtraOpen] = useState(false)
  const [checkTask, setCheckTask] = useState(null)
  const [review, setReview] = useState(null)
  const [removing, setRemoving] = useState(null)
  const [finishing, setFinishing] = useState(false)
  const [discuss, setDiscuss] = useState(null)

  const load = useCallback(async () => {
    try { setPlan(await plansApi.get(id)); setError('') } catch (err) { setError(extractErrorMessage(err)) }
  }, [id])
  useEffect(() => { load() }, [load])

  // Runs one action against the plan; the server returns the whole new plan, so the screen never drifts from the rules it enforces.
  const run = async (action, success) => {
    try { setPlan(await action()); if (success) toast.success(success); return true }
    catch (err) { toast.error(extractErrorMessage(err)); load(); return false }
  }
  const act = async (action, success) => { setBusy(true); try { await run(action, success) } finally { setBusy(false) } }

  if (error) return <ErrorState message={error} onRetry={load} />
  if (!plan) return <LoadingState />

  const employee = plan.side === 'employee'
  const s = plan.summary
  const meta = PLAN_STATUS[plan.status] || PLAN_STATUS.DRAFT
  const groups = groupByDay(plan.tasks)

  const saveTask = async (payload) => {
    const ok = await run(() => (taskModal.task ? plansApi.updateTask(id, taskModal.task.id, payload) : plansApi.addTask(id, payload)),
      taskModal.task ? 'Task saved' : 'Task added')
    if (ok) setTaskModal({ open: false, task: null })
  }
  const saveExtra = async (payload) => { if (await run(() => plansApi.addExtra(id, payload), 'Extra work added')) setExtraOpen(false) }
  const saveCheckIn = async (payload) => { if (await run(() => plansApi.checkIn(id, checkTask.id, payload), 'Checked off')) setCheckTask(null) }
  const saveReview = async (decision, comment) => {
    const ok = await run(() => plansApi.review(id, decision, comment), decision === 'APPROVE' ? 'Plan approved' : 'Sent back for changes')
    if (ok) setReview(null)
  }
  const exportCsv = async () => { try { await plansApi.exportCsv(id) } catch (err) { toast.error(extractErrorMessage(err)) } }

  return (
    <>
      <PageHeader title={plan.problem_title}
        subtitle={`${employee ? plan.company : plan.employee_name} · ${plan.hours_per_week} h a week, so up to ${hoursLabel(plan.daily_hours)} a working day · ${formatDate(plan.start_date)}${plan.end_date ? ` to ${formatDate(plan.end_date)}` : ''}`}
        action={<>
          {plan.visible && plan.tasks.length > 0 && <Button variant="secondary" icon={Download} onClick={exportCsv}>Timesheet CSV</Button>}
          {plan.can_add_extra && <Button variant="secondary" icon={Plus} onClick={() => setExtraOpen(true)}>Add extra work</Button>}
          {plan.can_edit && <Button icon={Plus} onClick={() => setTaskModal({ open: true, task: null })}>Add task</Button>}
        </>} />

      <div className="flex items-center gap-3 flex-wrap mb-2" role="status">
        <Badge tone={meta.tone}>{meta.label}</Badge>
        {plan.approved_at && <Badge tone={(HEALTH[plan.health] || HEALTH.NOT_STARTED).tone}>{(HEALTH[plan.health] || HEALTH.NOT_STARTED).label}</Badge>}
        <span className="text-sm text-ink-muted">{BANNERS[plan.side][plan.status]}</span>
      </div>
      {plan.auto_generated && <p className="text-sm text-ink-muted mb-2">This plan was drafted automatically from the agreed hours and dates, with a buffer before the deadline. {employee ? 'Adjust it if it does not fit.' : 'Change any task that does not fit.'}</p>}
      {plan.completion?.ready_to_complete && !employee && <p className="text-sm text-match-high mb-2">Every planned task is checked off. You can complete the project and release the employee.</p>}
      {plan.closed_at && plan.completion && (
        <p className="text-sm text-ink-muted mb-2">Closed {utcDateTime(plan.closed_at)}: {plan.completion.tasks_done} of {plan.completion.tasks_total} tasks done ({plan.completion.done_on_time} on time, {plan.completion.done_late} late), {hoursLabel(plan.completion.spent_hours)} spent of {hoursLabel(plan.completion.planned_hours)} planned{plan.completion.extra_hours ? `, including ${hoursLabel(plan.completion.extra_hours)} extra` : ''}{plan.completion.hours_variance_percent != null ? `. Finished tasks took ${plan.completion.hours_variance_percent > 0 ? '+' : ''}${plan.completion.hours_variance_percent}% against their estimates` : ''}.</p>
      )}
      {plan.modified_since_approval && <p className="text-sm text-match-mid mb-2">Changed since it was approved. The employer needs to approve the new version.</p>}
      {plan.reviewer_comment && (
        <p className="text-sm text-ink border-l-2 border-accent pl-3 my-3"><span className="text-ink-muted">Comment from the employer{plan.reviewed_at ? ` (${utcDateTime(plan.reviewed_at)})` : ''}: </span>{plan.reviewer_comment}</p>
      )}
      {plan.allocation_status !== 'ACCEPTED' && <p className="text-sm text-ink-muted my-3">This assignment is {plan.allocation_status.toLowerCase()}, so the plan is read-only.</p>}

      <div className="flex gap-2 flex-wrap my-4">
        {plan.can_edit && plan.tasks.some((t) => !t.planned_date) && <Button variant="secondary" icon={CalendarClock} loading={busy} onClick={() => act(() => plansApi.schedule(id), 'Tasks placed on your days')}>Fit into my days</Button>}
        {plan.can_submit && <Button icon={Send} loading={busy} onClick={() => act(() => plansApi.submit(id), 'Sent for approval')}>Send for approval</Button>}
        {plan.can_review && <>
          <Button icon={ThumbsUp} onClick={() => setReview('APPROVE')}>Approve plan</Button>
          <Button variant="danger" icon={MessageSquareWarning} onClick={() => setReview('REQUEST_CHANGES')}>Ask for changes</Button>
        </>}
        {plan.can_complete && <Button variant="secondary" icon={Flag} onClick={() => setFinishing(true)}>Complete project</Button>}
      </div>

      <WeeklyGoals allocationId={id} live={plan.allocation_status === 'ACCEPTED'} onPlanChanged={load} />

      {plan.visible && plan.tasks.length > 0 && (
        <div className="mb-6">
          <div className="grid grid-cols-2 xl:grid-cols-4 gap-4 mb-4">
            <StatCard label="Done" value={`${s.tasks_done}/${s.tasks_total}`} tone={s.percent === 100 ? 'high' : 'default'} />
            <StatCard label="Hours spent" value={hoursLabel(s.spent_hours)} trend={`of ${hoursLabel(s.planned_hours)} planned${s.extra_hours ? `, incl. ${hoursLabel(s.extra_hours)} extra` : ''}`} />
            <StatCard label="Overdue" value={s.overdue} tone={s.overdue ? 'low' : 'default'} />
            <StatCard label="Without a day" value={s.unscheduled} tone={s.unscheduled ? 'mid' : 'default'} />
          </div>
          <div className="h-2 bg-surface-alt rounded-full overflow-hidden" role="progressbar" aria-valuenow={s.percent} aria-valuemin={0} aria-valuemax={100} aria-label="Progress">
            <div className="h-full bg-accent transition-all duration-500" style={{ width: `${s.percent}%` }} />
          </div>
          <p className="text-xs text-ink-faint mt-1.5">{s.percent}% of the planned hours are done</p>
        </div>
      )}

      {!plan.visible ? (
        <Card><EmptyState title="No plan to look at yet" description={`${plan.employee_name} has not sent a plan. You will see it here as soon as they do.`} /></Card>
      ) : plan.tasks.length === 0 ? (
        <Card><EmptyState title="The plan is empty" description={employee ? 'Break the work into tasks with a day and a time estimate each. The employer approves the plan before you start checking off.' : 'Nothing planned yet.'}
          action={plan.can_edit && <Button icon={Plus} onClick={() => setTaskModal({ open: true, task: null })}>Add the first task</Button>} /></Card>
      ) : (
        groups.map((g) => (
          <Card key={g.key || 'none'}>
            <h2 className="font-display font-semibold text-ink text-lg mb-1">{formatDay(g.key || null)}
              {g.key && <span className="text-sm font-normal text-ink-muted"> · {hoursLabel(g.tasks.reduce((a, t) => a + t.estimated_hours, 0))} planned</span>}</h2>
            <ul className="divide-y divide-border mb-4">
              {g.tasks.map((t) => (
                <li key={t.id} className="py-3 flex items-start gap-3">
                  {plan.can_check_in && g.key ? (
                    <button type="button" aria-label={t.status === 'DONE' ? `Undo check-in: ${t.title}` : `Check in: ${t.title}`} disabled={busy}
                      onClick={() => (t.status === 'DONE' ? act(() => plansApi.checkIn(id, t.id, { done: false }), 'Check-in undone') : setCheckTask(t))}
                      className={`mt-0.5 w-6 h-6 shrink-0 rounded border flex items-center justify-center transition-colors ${t.status === 'DONE' ? 'bg-match-high border-match-high text-white' : 'border-border-strong hover:border-accent'}`}>
                      {t.status === 'DONE' && <Check size={15} />}
                    </button>
                  ) : <span className={`mt-1.5 w-2.5 h-2.5 shrink-0 rounded-full ${t.status === 'DONE' ? 'bg-match-high' : 'bg-border-strong'}`} aria-hidden="true" />}
                  <div className="min-w-0 flex-1">
                    <p className={`font-medium ${t.status === 'DONE' ? 'text-ink-muted line-through' : 'text-ink'}`}>{t.title}
                      {t.priority && <Badge tone={t.priority === 'MUST' ? 'low' : t.priority === 'SHOULD' ? 'mid' : 'default'} className="ml-2">{t.priority === 'ESSENTIAL' ? 'Core' : t.priority === 'MUST' ? 'Must' : t.priority === 'SHOULD' ? 'Should' : 'Could'}</Badge>}
                      {t.phase && <Badge tone="default" className="ml-2">{t.phase}</Badge>}
                      {t.overdue && <Badge tone="low" className="ml-2">Overdue</Badge>}
                      {t.is_extra && <Badge tone="mid" className="ml-2">Extra</Badge>}
                      {!t.is_extra && t.origin === 'AUTO' && <Badge tone="default" className="ml-2">Auto</Badge>}
                      {t.origin === 'EMPLOYER' && <Badge tone="default" className="ml-2">Employer</Badge>}</p>
                    {t.description && <p className="text-sm text-ink-muted mt-0.5 whitespace-pre-line">{t.description}</p>}
                    {t.sources?.length > 0 && <p className="text-xs mt-1 flex flex-wrap gap-x-3 gap-y-1">{t.sources.map((r) => <a key={r.url} href={r.url} target="_blank" rel="noopener noreferrer" className="text-accent underline" title={r.why}>{r.title}</a>)}</p>}
                    <p className="text-xs text-ink-faint mt-1">
                      {t.status === 'DONE' ? `Done ${utcDateTime(t.completed_at)} · ${hoursLabel(t.actual_hours)} spent (planned ${hoursLabel(t.estimated_hours)})` : `Planned ${hoursLabel(t.estimated_hours)}`}
                    </p>
                    {t.completion_note && <p className="text-sm text-ink mt-1">Note: {t.completion_note}</p>}
                  </div>
                  <button type="button" aria-label={`Discuss ${t.title}`} className="p-2 text-ink-muted hover:text-ink shrink-0 flex items-center gap-1 text-xs" onClick={() => setDiscuss(t)}>
                    <MessageCircle size={16} />{t.comment_count > 0 && <span>{t.comment_count}</span>}
                  </button>
                  {t.is_extra && plan.can_add_extra && (
                    <button type="button" aria-label={`Delete ${t.title}`} className="p-2 text-ink-muted hover:text-match-low" onClick={() => setRemoving(t)}><Trash2 size={16} /></button>
                  )}
                  {plan.can_edit && t.status !== 'DONE' && (
                    <div className="flex gap-1 shrink-0">
                      <button type="button" aria-label={`Edit ${t.title}`} className="p-2 text-ink-muted hover:text-ink" onClick={() => setTaskModal({ open: true, task: t })}><Pencil size={16} /></button>
                      <button type="button" aria-label={`Delete ${t.title}`} className="p-2 text-ink-muted hover:text-match-low" onClick={() => setRemoving(t)}><Trash2 size={16} /></button>
                    </div>
                  )}
                </li>
              ))}
            </ul>
          </Card>
        ))
      )}

      <PlanHistory allocationId={id} refreshKey={`${plan.revision}-${plan.status}-${plan.tasks.length}-${plan.summary.tasks_done}-${plan.summary.extra_hours}`} />

      <TaskModal open={taskModal.open} task={taskModal.task} plan={plan} onSave={saveTask} onClose={() => setTaskModal({ open: false, task: null })} />
      <ExtraWorkModal open={extraOpen} plan={plan} onSave={saveExtra} onClose={() => setExtraOpen(false)} />
      <CheckInModal open={!!checkTask} task={checkTask} onSave={saveCheckIn} onClose={() => setCheckTask(null)} />
      <ReviewModal open={!!review} mode={review} onSave={saveReview} onClose={() => setReview(null)} />
      <CommentsModal open={!!discuss} allocationId={id} task={discuss} canWrite={plan.allocation_status === 'ACCEPTED'} onClose={() => setDiscuss(null)} onChanged={load} />
      <ConfirmModal open={finishing} title="Complete this project?" confirmLabel="Complete and release"
        message={`${plan.employee_name} is released and their ${plan.hours_per_week} h a week become available for new work right away.${plan.open_tasks ? ` ${plan.open_tasks} planned task${plan.open_tasks > 1 ? 's are' : ' is'} not checked off; they stay in the plan as not done.` : ''}`}
        onClose={() => setFinishing(false)}
        onConfirm={async () => { setFinishing(false); await act(async () => { await plansApi.complete(id, plan.open_tasks > 0); return plansApi.get(id) }, 'Project completed, hours released') }} />
      <ConfirmModal open={!!removing} danger title="Delete this task?" message={removing ? `"${removing.title}" is removed from the plan, and the plan changes accordingly.` : ''} confirmLabel="Delete"
        onClose={() => setRemoving(null)} onConfirm={async () => { const t = removing; setRemoving(null); await act(() => plansApi.deleteTask(id, t.id), 'Task deleted') }} />
    </>
  )
}
