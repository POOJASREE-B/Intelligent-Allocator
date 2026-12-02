import React, { useEffect, useMemo, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { Plus, Trash2, ListChecks, Send } from 'lucide-react'
import { employerApi } from '../../api/employer'
import { catalogApi } from '../../api/catalog'
import { extractErrorMessage } from '../../api/client'
import { useDebounced, useUnsavedWarning } from '../../hooks'
import { useToast } from '../../context/ToastContext'
import PageHeader from '../../components/ui/PageHeader'
import { Card, CardHeader } from '../../components/ui/Card'
import { Field, Input, Textarea, Select } from '../../components/ui/FormControls'
import Button from '../../components/ui/Button'
import { LoadingState } from '../../components/ui/States'
import SkillPicker from '../../components/skills/SkillPicker'
import MatchCard from '../../components/matching/MatchCard'
import RankingNote from '../../components/matching/RankingNote'
import BlueprintPanel from '../../components/blueprint/BlueprintPanel'
import { LEVELS } from '../../utils/enums'

let rowCounter = 0
const newRow = (skill = { skill_id: null, label: '' }, importance = 'MUST') => ({ key: ++rowCounter, skill, importance, min_level: 3 })

export default function ProblemFormPage() {
  const navigate = useNavigate()
  const toast = useToast()
  const [form, setForm] = useState({ title: '', description: '', team_size: 1, hours_per_week: 20, start_date: '', end_date: '' })
  const [rows, setRows] = useState([newRow()])
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')
  const [suggesting, setSuggesting] = useState(false)
  const [preview, setPreview] = useState({ loading: false, data: null, error: '' })
  const [blueprint, setBlueprint] = useState(null)

  const set = (field) => (e) => setForm((f) => ({ ...f, [field]: e.target.value }))
  const requirements = useMemo(() => rows.filter((r) => r.skill.label.trim()).map((r) => ({
    skill_id: r.skill.skill_id, label: r.skill.skill_id ? null : r.skill.label.trim(), importance: r.importance, min_level: Number(r.min_level),
  })), [rows])
  const payload = useMemo(() => ({
    title: form.title.trim(), description: form.description.trim(), team_size: Number(form.team_size) || 1, hours_per_week: Number(form.hours_per_week) || 1,
    start_date: form.start_date || null, end_date: form.end_date || null, requirements,
  }), [form, requirements])
  const ready = payload.title.length >= 3 && payload.description.length >= 10
  const debounced = useDebounced(JSON.stringify(payload), 700)

  // Live preview: every change to the problem re-ranks the people, so the employer sees options while typing.
  useEffect(() => {
    const body = JSON.parse(debounced)
    if (body.title.length < 3 || body.description.length < 10) { setPreview({ loading: false, data: null, error: '' }); setBlueprint(null); return }
    let cancelled = false
    employerApi.blueprintPreview(body).then((data) => { if (!cancelled) setBlueprint(data) }).catch(() => { if (!cancelled) setBlueprint(null) })
    setPreview((p) => ({ ...p, loading: true, error: '' }))
    employerApi.preview({ ...body, limit: 6 })
      .then((data) => { if (!cancelled) setPreview({ loading: false, data, error: '' }) })
      .catch((err) => { if (!cancelled) setPreview({ loading: false, data: null, error: extractErrorMessage(err) }) })
    return () => { cancelled = true }
  }, [debounced])

  const suggest = async () => {
    setSuggesting(true)
    try {
      const found = await catalogApi.extract(`${form.title}\n${form.description}`)
      const have = new Set(rows.map((r) => r.skill.skill_id).filter(Boolean))
      const additions = found.filter((s) => !have.has(s.skill_id)).slice(0, 12).map((s) => newRow({ skill_id: s.skill_id, label: s.label }, 'NICE'))
      setRows((current) => [...current.filter((r) => r.skill.label.trim()), ...additions])
      toast.info(additions.length ? `Added ${additions.length} skills found in your description - mark the ones you really need as "Must have".` : 'No new catalogue skills found in the text.')
    } catch (err) { toast.error(extractErrorMessage(err)) } finally { setSuggesting(false) }
  }
  useUnsavedWarning(!saving && !!(form.title.trim() || form.description.trim() || rows.some((r) => r.skill.label.trim())))
  const updateRow = (key, patch) => setRows((current) => current.map((r) => (r.key === key ? { ...r, ...patch } : r)))

  const submit = async (e) => {
    e.preventDefault(); setError('')
    if (!ready) { setError('Give the problem a title and describe it in at least a sentence.'); return }
    setSaving(true)
    try { const created = await employerApi.createProblem(payload); toast.success('Problem posted'); navigate(`/problems/${created.id}`) }
    catch (err) { setError(extractErrorMessage(err)) } finally { setSaving(false) }
  }

  return (
    <>
      <PageHeader title="Post a problem" subtitle="The list on the right updates as you type - nothing is saved or sent to anyone until you post." />
      <div className="grid xl:grid-cols-5 gap-6 items-start">
        <form onSubmit={submit} className="xl:col-span-3 flex flex-col gap-6" noValidate>
          <Card className="flex flex-col gap-4">
            <CardHeader title="The problem" />
            {error && <div role="alert" className="bg-match-low/10 border border-match-low/20 text-match-low text-sm rounded-lg px-3 py-2">{error}</div>}
            <Field label="Title" required><Input value={form.title} onChange={set('title')} maxLength={200} placeholder="e.g. Build an orders API" /></Field>
            <Field label="Describe the problem" required hint="Plain words are fine. This text is also compared with people's profiles and documents."><Textarea rows={6} value={form.description} onChange={set('description')} maxLength={20000} /></Field>
            <div className="grid grid-cols-2 xl:grid-cols-4 gap-4">
              <Field label="People needed"><Input type="number" min="1" max="200" value={form.team_size} onChange={set('team_size')} /></Field>
              <Field label="Hours / week each"><Input type="number" min="1" max="80" value={form.hours_per_week} onChange={set('hours_per_week')} /></Field>
              <Field label="Start"><Input type="date" value={form.start_date} onChange={set('start_date')} /></Field>
              <Field label="End"><Input type="date" value={form.end_date} onChange={set('end_date')} /></Field>
            </div>
          </Card>
          <Card className="flex flex-col gap-4">
            <CardHeader title="Tech stack and skills" subtitle="Pick the skills you need and the minimum level. Without any, we infer them from the description."
              action={<Button type="button" variant="secondary" size="sm" icon={ListChecks} loading={suggesting} onClick={suggest} disabled={!form.description.trim() && !form.title.trim()}>Find in description</Button>} />
            {rows.map((row) => (
              <div key={row.key} className="grid sm:grid-cols-[1fr_auto_auto_auto] gap-2 items-start">
                <SkillPicker value={row.skill} onChange={(skill) => updateRow(row.key, { skill })} placeholder="Skill, e.g. React, PostgreSQL, Kubernetes" aria-label="Required skill" />
                <Select aria-label="Importance" value={row.importance} onChange={(e) => updateRow(row.key, { importance: e.target.value })}><option value="MUST">Must have</option><option value="NICE">Nice to have</option></Select>
                <Select aria-label="Minimum level" value={row.min_level} onChange={(e) => updateRow(row.key, { min_level: e.target.value })}>{LEVELS.map((l) => <option key={l.value} value={l.value}>{l.value} · {l.label}</option>)}</Select>
                <button type="button" className="p-2 rounded-lg text-ink-muted hover:text-match-low hover:bg-match-low/10 justify-self-end" aria-label="Remove skill" onClick={() => setRows((c) => (c.length > 1 ? c.filter((r) => r.key !== row.key) : [newRow()]))}><Trash2 size={16} /></button>
              </div>
            ))}
            <div><Button type="button" variant="ghost" size="sm" icon={Plus} onClick={() => setRows((c) => [...c, newRow()])}>Add skill</Button></div>
          </Card>
          <BlueprintPanel blueprint={blueprint} currentHoursPerWeek={Number(form.hours_per_week)} onUseRecommended={(h) => setForm((f) => ({ ...f, hours_per_week: Math.min(80, h) }))} />
          <div className="flex justify-end"><Button type="submit" icon={Send} loading={saving} disabled={!ready}>Post problem</Button></div>
        </form>

        <div className="xl:col-span-2 xl:sticky xl:top-4 flex flex-col gap-3">
          <h2 className="font-display font-semibold text-ink">Best matches right now</h2>
          {!ready ? <Card><p className="text-sm text-ink-muted">Add a title and a short description to see who fits.</p></Card>
            : preview.error ? <Card><p className="text-sm text-match-low" role="alert">{preview.error}</p></Card>
            : !preview.data ? <LoadingState label="Finding people…" /> : (
              <>
                <p className="text-xs text-ink-muted">{preview.data.eligible_candidates} of {preview.data.total_candidates} people have enough free hours{preview.loading ? ' · updating…' : ''}</p>
                <RankingNote model={preview.data.ranking_model} />
                {preview.data.requirements_used.length > 0 && preview.data.requirements_used.length !== requirements.length && <p className="text-xs text-ink-faint">Using skills inferred from your description: {preview.data.requirements_used.map((r) => r.label).join(', ')}</p>}
                {preview.data.results.length === 0 ? <Card><p className="text-sm text-ink-muted">Nobody available matches yet. Try fewer must-have skills or fewer hours.</p></Card>
                  : preview.data.results.map((m, i) => <MatchCard key={m.employee_id} match={m} rank={i + 1} rankingKind={preview.data.ranking_model?.kind} />)}
              </>
            )}
        </div>
      </div>
    </>
  )
}
