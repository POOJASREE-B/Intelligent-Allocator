import React, { useCallback, useEffect, useState } from 'react'
import { plansApi } from '../../api/plans'
import { extractErrorMessage } from '../../api/client'
import { utcDateTime } from '../../utils/format'
import Modal from '../ui/Modal'
import Button from '../ui/Button'
import { Field, Input, Textarea } from '../ui/FormControls'
import { localIsoDay, hoursLabel } from '../../utils/format'

/** Add or edit one task. The server is the judge of the rules (weekends, daily limit); the form only helps to stay inside them. */
export function TaskModal({ open, task, plan, onSave, onClose }) {
  const [form, setForm] = useState({ title: '', description: '', hours: '1', day: '' })
  const [busy, setBusy] = useState(false)
  useEffect(() => {
    if (open) setForm(task ? { title: task.title, description: task.description || '', hours: String(task.estimated_hours), day: task.planned_date || '' }
      : { title: '', description: '', hours: '1', day: '' })
  }, [open, task])
  const set = (key) => (e) => setForm((f) => ({ ...f, [key]: e.target.value }))
  const hours = Number(form.hours)
  const valid = form.title.trim().length >= 2 && hours >= 0.25 && hours <= plan.daily_hours && Math.round(hours * 4) === hours * 4
  const submit = async (e) => {
    e.preventDefault()
    setBusy(true)
    try { await onSave({ title: form.title.trim(), description: form.description.trim(), estimated_hours: hours, planned_date: form.day || null }) }
    finally { setBusy(false) }
  }
  return (
    <Modal open={open} onClose={onClose} title={task ? 'Edit task' : 'Add a task'}>
      <form onSubmit={submit} className="space-y-4">
        <Field label="What will you do?" required><Input value={form.title} onChange={set('title')} maxLength={200} autoFocus placeholder="e.g. Train the baseline classifier" /></Field>
        <Field label="Description" hint="What done looks like. The employer reads this when approving."><Textarea rows={3} value={form.description} onChange={set('description')} maxLength={2000} /></Field>
        <div className="grid grid-cols-2 gap-4">
          <Field label="Estimated hours" required hint={`Quarter hours, up to ${hoursLabel(plan.daily_hours)} (one working day).`}>
            <Input type="number" min="0.25" max={plan.daily_hours} step="0.25" value={form.hours} onChange={set('hours')} />
          </Field>
          <Field label="Day" hint="Weekdays only. Leave empty to place it later.">
            <Input type="date" value={form.day} min={task?.planned_date && task.planned_date < localIsoDay() ? task.planned_date : localIsoDay()} max={plan.end_date || undefined} onChange={set('day')} />
          </Field>
        </div>
        <div className="flex justify-end gap-2 pt-1">
          <Button type="button" variant="secondary" onClick={onClose}>Cancel</Button>
          <Button type="submit" loading={busy} disabled={!valid}>{task ? 'Save task' : 'Add task'}</Button>
        </div>
      </form>
    </Modal>
  )
}

/** Extra work: something done that the plan did not contain (or more than planned). It is recorded as done, beside the plan. */
export function ExtraWorkModal({ open, plan, onSave, onClose }) {
  const [form, setForm] = useState({ title: '', description: '', hours: '1', day: '' })
  const [busy, setBusy] = useState(false)
  useEffect(() => { if (open) setForm({ title: '', description: '', hours: '1', day: localIsoDay() }) }, [open])
  const set = (key) => (e) => setForm((f) => ({ ...f, [key]: e.target.value }))
  const hours = Number(form.hours)
  const valid = form.title.trim().length >= 2 && hours >= 0.25 && hours <= 12 && Math.round(hours * 4) === hours * 4 && !!form.day
  const submit = async (e) => {
    e.preventDefault()
    setBusy(true)
    try { await onSave({ title: form.title.trim(), description: form.description.trim(), hours_spent: hours, day: form.day }) } finally { setBusy(false) }
  }
  return (
    <Modal open={open} onClose={onClose} title="Add extra work">
      <form onSubmit={submit} className="space-y-4">
        <Field label="What did you do?" required><Input value={form.title} onChange={set('title')} maxLength={200} autoFocus placeholder="e.g. Fixed a production bug" /></Field>
        <Field label="Details" hint="The employer is told and reads this."><Textarea rows={3} value={form.description} onChange={set('description')} maxLength={2000} /></Field>
        <div className="grid grid-cols-2 gap-4">
          <Field label="Hours spent" required hint="Quarter hours, up to 12.">
            <Input type="number" min="0.25" max="12" step="0.25" value={form.hours} onChange={set('hours')} />
          </Field>
          <Field label="Day" hint="Today or an earlier day of the assignment.">
            <Input type="date" value={form.day} min={plan?.start_date || undefined} max={localIsoDay()} onChange={set('day')} />
          </Field>
        </div>
        <div className="flex justify-end gap-2 pt-1">
          <Button type="button" variant="secondary" onClick={onClose}>Cancel</Button>
          <Button type="submit" loading={busy} disabled={!valid}>Add to my work</Button>
        </div>
      </form>
    </Modal>
  )
}

/** Checking a task off: the hours actually spent (they may differ from the estimate) and an optional note for the employer. */
export function CheckInModal({ open, task, onSave, onClose }) {
  const [hours, setHours] = useState('')
  const [note, setNote] = useState('')
  const [busy, setBusy] = useState(false)
  useEffect(() => { if (open && task) { setHours(String(task.estimated_hours)); setNote('') } }, [open, task])
  const value = Number(hours)
  const valid = value > 0 && value <= 16 && Math.round(value * 4) === value * 4
  const submit = async (e) => {
    e.preventDefault()
    setBusy(true)
    try { await onSave({ done: true, hours_spent: value, note: note.trim() }) } finally { setBusy(false) }
  }
  return (
    <Modal open={open} onClose={onClose} title="Check in this task" width="max-w-md">
      {task && (
        <form onSubmit={submit} className="space-y-4">
          <p className="text-sm text-ink"><span className="font-medium">{task.title}</span><span className="text-ink-muted"> · planned {hoursLabel(task.estimated_hours)}</span></p>
          <Field label="Hours you actually spent" required hint="Quarter hours. This goes into the timesheet.">
            <Input type="number" min="0.25" max="16" step="0.25" value={hours} onChange={(e) => setHours(e.target.value)} autoFocus />
          </Field>
          <Field label="Note for the employer" hint="Optional: what was delivered, what changed.">
            <Textarea rows={3} value={note} onChange={(e) => setNote(e.target.value)} maxLength={1000} />
          </Field>
          <div className="flex justify-end gap-2">
            <Button type="button" variant="secondary" onClick={onClose}>Cancel</Button>
            <Button type="submit" loading={busy} disabled={!valid}>Mark as done</Button>
          </div>
        </form>
      )}
    </Modal>
  )
}

export function ReviewModal({ open, mode, onSave, onClose }) {
  const [comment, setComment] = useState('')
  const [busy, setBusy] = useState(false)
  useEffect(() => { if (open) setComment('') }, [open])
  const changes = mode === 'REQUEST_CHANGES'
  const valid = !changes || comment.trim().length >= 3
  const submit = async (e) => {
    e.preventDefault()
    setBusy(true)
    try { await onSave(mode, comment.trim()) } finally { setBusy(false) }
  }
  return (
    <Modal open={open} onClose={onClose} title={changes ? 'Ask for changes' : 'Approve this plan'} width="max-w-md">
      <form onSubmit={submit} className="space-y-4">
        <Field label={changes ? 'What should change?' : 'Comment (optional)'} required={changes}
          hint={changes ? 'The employee sees this and sends a revised plan.' : 'Approving lets the employee start checking tasks off.'}>
          <Textarea rows={4} value={comment} onChange={(e) => setComment(e.target.value)} maxLength={1000} autoFocus />
        </Field>
        <div className="flex justify-end gap-2">
          <Button type="button" variant="secondary" onClick={onClose}>Cancel</Button>
          <Button type="submit" variant={changes ? 'danger' : 'primary'} loading={busy} disabled={!valid}>{changes ? 'Send back' : 'Approve plan'}</Button>
        </div>
      </form>
    </Modal>
  )
}

/** The conversation about one task. Both people on the assignment can read and write; it closes when the assignment ends. */
export function CommentsModal({ open, allocationId, task, canWrite, onClose, onChanged }) {
  const [items, setItems] = useState(null)
  const [text, setText] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const load = useCallback(async () => {
    try { setItems(await plansApi.comments(allocationId, task.id)); setError('') } catch (err) { setError(extractErrorMessage(err)) }
  }, [allocationId, task])
  useEffect(() => { if (open && task) { setItems(null); setText(''); load() } }, [open, task, load])
  const send = async (e) => {
    e.preventDefault()
    setBusy(true)
    try { setItems(await plansApi.addComment(allocationId, task.id, text.trim())); setText(''); onChanged?.() }
    catch (err) { setError(extractErrorMessage(err)) } finally { setBusy(false) }
  }
  return (
    <Modal open={open} onClose={onClose} title={task ? `Discussion: ${task.title}` : 'Discussion'}>
      {error && <p className="text-sm text-match-low mb-3" role="alert">{error}</p>}
      {items === null && !error ? <p className="text-sm text-ink-muted">Loading…</p> : (
        <ul className="space-y-3 mb-4">
          {(items || []).length === 0 && <li className="text-sm text-ink-muted">No messages yet.</li>}
          {(items || []).map((c) => (
            <li key={c.id} className={`border-l-2 pl-3 ${c.mine ? 'border-accent' : 'border-border-strong'}`}>
              <p className="text-xs text-ink-faint">{c.mine ? 'You' : c.author_name} ({c.side}) · {utcDateTime(c.created_at)}</p>
              <p className="text-sm text-ink whitespace-pre-line">{c.body}</p>
            </li>
          ))}
        </ul>
      )}
      {canWrite ? (
        <form onSubmit={send} className="space-y-3">
          <Field label="Write a message"><Textarea rows={3} value={text} onChange={(e) => setText(e.target.value)} maxLength={1000} /></Field>
          <div className="flex justify-end"><Button type="submit" loading={busy} disabled={!text.trim()}>Send</Button></div>
        </form>
      ) : <p className="text-xs text-ink-faint">This assignment has ended, so the discussion is closed.</p>}
    </Modal>
  )
}
