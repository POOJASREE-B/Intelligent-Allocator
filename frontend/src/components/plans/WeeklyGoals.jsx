import React, { useCallback, useEffect, useState } from 'react'
import { Plus, Pencil, Trash2, Sparkles, ChevronDown } from 'lucide-react'
import { plansApi } from '../../api/plans'
import { extractErrorMessage } from '../../api/client'
import { useToast } from '../../context/ToastContext'
import { Card } from '../ui/Card'
import Badge from '../ui/Badge'
import Button from '../ui/Button'
import Modal from '../ui/Modal'
import ConfirmModal from '../ui/ConfirmModal'
import { Field, Input, Textarea, Select } from '../ui/FormControls'
import { LoadingState } from '../ui/States'
import { formatDate, formatDay, hoursLabel } from '../../utils/format'

const STATUS = {
  NOT_PLANNED: { label: 'No tasks yet', tone: 'mid' }, IN_PROGRESS: { label: 'In progress', tone: 'accent' },
  DONE: { label: 'Done', tone: 'high' }, MISSED: { label: 'Missed', tone: 'low' },
}

const mondays = (weeks) => {
  const out = []
  const d = new Date()
  d.setDate(d.getDate() - ((d.getDay() + 6) % 7))
  for (let i = 0; i < 12; i++) {
    const day = new Date(d); day.setDate(d.getDate() + 7 * i)
    out.push(`${day.getFullYear()}-${String(day.getMonth() + 1).padStart(2, '0')}-${String(day.getDate()).padStart(2, '0')}`)
  }
  return out.filter((x) => !weeks || true)
}

function Why({ text }) {
  if (!text) return null
  return (
    <details className="group mt-1.5">
      <summary className="inline-flex items-center gap-1 cursor-pointer text-sm text-accent select-none list-none">
        <ChevronDown size={14} className="transition-transform group-open:rotate-180" aria-hidden="true" />Why this
      </summary>
      <p className="text-sm text-ink-muted mt-1 whitespace-pre-line">{text}</p>
    </details>
  )
}

/** The employer's goals for each week of the allocation, the planner's explained proposals, and (for the employee) turning a goal into days. */
export default function WeeklyGoals({ allocationId, live, onPlanChanged }) {
  const toast = useToast()
  const [data, setData] = useState(null)
  const [error, setError] = useState('')
  const [form, setForm] = useState(null)               // { goal?, week, title, description, hours }
  const [proposal, setProposal] = useState(null)       // the planner's week, for the employer
  const [dayPlan, setDayPlan] = useState(null)         // the planner's tasks, for the employee
  const [removing, setRemoving] = useState(null)
  const [busy, setBusy] = useState(false)

  const load = useCallback(async () => {
    try { setData(await plansApi.weeks(allocationId)); setError('') } catch (err) { setError(extractErrorMessage(err)) }
  }, [allocationId])
  useEffect(() => { load() }, [load])

  const guard = async (fn, success) => {
    setBusy(true)
    try { const result = await fn(); if (success) toast.success(success); await load(); return result } catch (err) { toast.error(extractErrorMessage(err)); return null } finally { setBusy(false) }
  }

  if (error) return <Card className="mb-6"><p className="text-sm text-match-low" role="alert">{error}</p></Card>
  if (!data) return <LoadingState />
  const employer = data.side === 'employer'
  const weeks = data.weeks

  const saveGoal = async (e) => {
    e.preventDefault()
    const hours = Number(form.hours)
    const payload = { title: form.title.trim(), description: form.description.trim(), target_hours: hours }
    const ok = await guard(() => (form.goal ? plansApi.editGoal(allocationId, form.goal.id, payload) : plansApi.addGoal(allocationId, { ...payload, week_start: form.week })), form.goal ? 'Goal saved' : 'Goal added')
    if (ok) setForm(null)
  }
  const askPlanner = async (week) => {
    setBusy(true)
    try { setProposal(await plansApi.proposeWeek(allocationId, week)) } catch (err) { toast.error(extractErrorMessage(err)) } finally { setBusy(false) }
  }
  const acceptProposal = async () => {
    const ok = await guard(async () => {
      for (const g of proposal.goals) {
        await plansApi.addGoal(allocationId, { week_start: proposal.week_start, title: g.title, description: g.description, target_hours: g.target_hours, source: 'PLANNER', rationale: g.rationale })
      }
    }, 'Goals added to the week')
    if (ok !== null) setProposal(null)
  }
  const askDays = async (week) => {
    setBusy(true)
    try { setDayPlan(await plansApi.proposeTasks(allocationId, week)) } catch (err) { toast.error(extractErrorMessage(err)) } finally { setBusy(false) }
  }
  const acceptDays = async () => {
    const ok = await guard(async () => {
      for (const t of dayPlan.tasks) {
        await plansApi.addTask(allocationId, { title: t.title, description: t.description, estimated_hours: t.estimated_hours, planned_date: t.planned_date, weekly_goal_id: t.weekly_goal_id, rationale: t.rationale })
      }
    }, 'Tasks added to your plan')
    if (ok !== null) { setDayPlan(null); onPlanChanged?.() }
  }

  return (
    <section className="mb-8" aria-label="Weekly goals">
      <div className="flex items-center justify-between gap-3 flex-wrap mb-2">
        <h2 className="font-display text-xl font-semibold text-ink">Weekly goals</h2>
        {data.can_set && (
          <div className="flex gap-2">
            <Button variant="secondary" icon={Sparkles} loading={busy} onClick={() => askPlanner(null)}>Plan the week with the planner</Button>
            <Button icon={Plus} onClick={() => setForm({ week: mondays()[0], title: '', description: '', hours: '4' })}>Add a goal</Button>
          </div>
        )}
      </div>
      <p className="text-sm text-ink-muted mb-3">
        {employer ? `Set what each week must achieve. Together the goals of a week cannot exceed the ${data.hours_per_week} h a week agreed with the employee.`
          : 'The employer sets what each week must achieve. Turn a goal into daily tasks yourself, or let the planner propose them and explain each choice.'}
      </p>
      {weeks.length === 0 ? <Card><p className="text-sm text-ink-muted">No weekly goals yet.</p></Card> : weeks.map((w) => (
        <Card key={w.week_start} className="mb-4">
          <div className="flex items-start justify-between gap-3 flex-wrap">
            <div>
              <h3 className="font-display font-semibold text-ink">Week of {formatDay(w.week_start)}{w.current && <Badge tone="accent" className="ml-2">This week</Badge>}</h3>
              <p className="text-sm text-ink-muted">{hoursLabel(w.assigned_hours)} assigned of {hoursLabel(w.capacity_hours)} available · {hoursLabel(w.planned_hours)} planned in tasks · {hoursLabel(w.done_hours)} done</p>
            </div>
            {live && !employer && w.goals.length > 0 && <Button variant="secondary" icon={Sparkles} loading={busy} onClick={() => askDays(w.week_start)}>Plan my days from these goals</Button>}
          </div>
          {w.goals.length === 0 ? <p className="text-sm text-ink-faint mt-2">No goals for this week.</p> : (
            <ul className="divide-y divide-border mt-2">
              {w.goals.map((g) => (
                <li key={g.id} className="py-3 flex items-start gap-3">
                  <div className="min-w-0 flex-1">
                    <p className="font-medium text-ink">{g.title} <Badge tone={STATUS[g.status].tone} className="ml-1">{STATUS[g.status].label}</Badge>
                      {g.source === 'PLANNER' && <Badge tone="neutral" className="ml-1">Planner</Badge>}</p>
                    {g.description && <p className="text-sm text-ink-muted mt-0.5">{g.description}</p>}
                    <p className="text-xs text-ink-faint mt-1">Goal {hoursLabel(g.target_hours)} · tasks planned {hoursLabel(g.planned_hours)} · {g.tasks_done}/{g.task_count} tasks done ({hoursLabel(g.done_hours)} spent)</p>
                    <Why text={g.rationale} />
                  </div>
                  {data.can_set && (
                    <div className="flex gap-1 shrink-0">
                      <button type="button" className="p-2 text-ink-muted hover:text-ink" aria-label={`Edit ${g.title}`} onClick={() => setForm({ goal: g, title: g.title, description: g.description || '', hours: String(g.target_hours), week: g.week_start })}><Pencil size={16} /></button>
                      <button type="button" className="p-2 text-ink-muted hover:text-match-low" aria-label={`Delete ${g.title}`} onClick={() => setRemoving(g)}><Trash2 size={16} /></button>
                    </div>
                  )}
                </li>
              ))}
            </ul>
          )}
          {data.can_set && <div className="mt-2"><Button variant="secondary" size="sm" icon={Sparkles} loading={busy} onClick={() => askPlanner(w.week_start)}>Plan this week with the planner</Button></div>}
        </Card>
      ))}

      <Modal open={!!form} onClose={() => setForm(null)} title={form?.goal ? 'Edit weekly goal' : 'Add a weekly goal'}>
        {form && (
          <form onSubmit={saveGoal} className="space-y-4">
            {!form.goal && (
              <Field label="Week" hint="Goals belong to a Monday-to-Friday week.">
                <Select value={form.week} onChange={(e) => setForm({ ...form, week: e.target.value })}>{mondays().map((m) => <option key={m} value={m}>{formatDate(m)}</option>)}</Select>
              </Field>
            )}
            <Field label="Goal" required><Input value={form.title} onChange={(e) => setForm({ ...form, title: e.target.value })} maxLength={200} autoFocus placeholder="e.g. Ship the order API" /></Field>
            <Field label="What done looks like"><Textarea rows={3} value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })} maxLength={2000} /></Field>
            <Field label="Hours" required hint="Quarter hours. All goals of a week together stay within the agreed hours.">
              <Input type="number" min="0.25" step="0.25" value={form.hours} onChange={(e) => setForm({ ...form, hours: e.target.value })} />
            </Field>
            <div className="flex justify-end gap-2"><Button type="button" variant="secondary" onClick={() => setForm(null)}>Cancel</Button><Button type="submit" loading={busy} disabled={form.title.trim().length < 2 || !(Number(form.hours) >= 0.25)}>Save goal</Button></div>
          </form>
        )}
      </Modal>

      <Modal open={!!proposal} onClose={() => setProposal(null)} title="The planner's proposal for the week" width="max-w-2xl">
        {proposal && (
          <div className="space-y-4">
            <p className="text-sm text-ink-muted">Week of {formatDate(proposal.week_start)} · {hoursLabel(proposal.capacity_hours)} still to assign.</p>
            {proposal.goals.length === 0 ? <p className="text-ink">{proposal.flow}</p> : (
              <>
                <ol className="space-y-3">
                  {proposal.goals.map((g) => (
                    <li key={g.requirement_id} className="border border-border rounded-lg p-3">
                      <p className="font-medium text-ink">{g.rank}. {g.title} <span className="text-ink-muted font-normal">· {hoursLabel(g.target_hours)}</span></p>
                      <p className="text-sm text-ink-muted mt-0.5">{g.description}</p>
                      <Why text={g.rationale} />
                    </li>
                  ))}
                </ol>
                <p className="text-sm text-ink-muted">{proposal.flow}</p>
                <p className="text-xs text-ink-faint">What was learned: {proposal.learned.weights_evidence} Tasks run at {proposal.learned.duration_factor}x their estimates ({proposal.learned.duration_evidence})</p>
              </>
            )}
            <div className="flex justify-end gap-2"><Button variant="secondary" onClick={() => setProposal(null)}>Close</Button>
              {proposal.goals.length > 0 && <Button loading={busy} onClick={acceptProposal}>Use these goals</Button>}</div>
          </div>
        )}
      </Modal>

      <Modal open={!!dayPlan} onClose={() => setDayPlan(null)} title="The planner's tasks for your days" width="max-w-2xl">
        {dayPlan && (
          <div className="space-y-4">
            {dayPlan.tasks.length === 0 ? <p className="text-ink">Nothing to add: {dayPlan.notes.join(' ') || 'your goals already have tasks.'}</p> : (
              <ul className="space-y-3">
                {dayPlan.tasks.map((t, i) => (
                  <li key={i} className="border border-border rounded-lg p-3">
                    <p className="font-medium text-ink">{t.title} <span className="text-ink-muted font-normal">· {formatDay(t.planned_date)} · {hoursLabel(t.estimated_hours)}</span></p>
                    <p className="text-xs text-ink-faint">For the goal: {t.goal_title}</p>
                    <Why text={t.rationale} />
                  </li>
                ))}
              </ul>
            )}
            {dayPlan.notes.length > 0 && <ul className="text-xs text-ink-faint space-y-1">{dayPlan.notes.map((n, i) => <li key={i}>{n}</li>)}</ul>}
            {dayPlan.unplaced_hours > 0 && <p className="text-sm text-match-mid">{hoursLabel(dayPlan.unplaced_hours)} did not fit on the free days of this week.</p>}
            <div className="flex justify-end gap-2"><Button variant="secondary" onClick={() => setDayPlan(null)}>Close</Button>
              {dayPlan.tasks.length > 0 && <Button loading={busy} onClick={acceptDays}>Add these to my plan</Button>}</div>
          </div>
        )}
      </Modal>

      <ConfirmModal open={!!removing} danger title="Remove this goal?" message={removing ? `"${removing.title}" is removed from the week. Tasks linked to it stay in the plan.` : ''} confirmLabel="Remove"
        onClose={() => setRemoving(null)} onConfirm={async () => { const g = removing; setRemoving(null); await guard(() => plansApi.deleteGoal(allocationId, g.id), 'Goal removed') }} />
    </section>
  )
}
