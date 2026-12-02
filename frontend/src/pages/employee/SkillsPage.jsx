import React, { useState } from 'react'
import { Plus, Trash2, Pencil, FileText } from 'lucide-react'
import { meApi } from '../../api/me'
import { extractErrorMessage } from '../../api/client'
import { useLoader } from '../../hooks'
import { useToast } from '../../context/ToastContext'
import PageHeader from '../../components/ui/PageHeader'
import { Card, CardHeader } from '../../components/ui/Card'
import { Field, Input } from '../../components/ui/FormControls'
import Button from '../../components/ui/Button'
import Badge from '../../components/ui/Badge'
import Modal from '../../components/ui/Modal'
import ConfirmModal from '../../components/ui/ConfirmModal'
import { EmptyState, LoadingState, ErrorState } from '../../components/ui/States'
import SkillPicker from '../../components/skills/SkillPicker'
import LevelInput, { LEVEL_EXAMPLES } from '../../components/skills/LevelInput'
import LevelDots from '../../components/skills/LevelDots'
import { EVIDENCE } from '../../utils/enums'

const EMPTY = { skill: { skill_id: null, label: '' }, level: '', years: '', notes: '' }

export default function SkillsPage() {
  const toast = useToast()
  const skills = useLoader(meApi.skills)
  const [editing, setEditing] = useState(null)        // null | 'new' | skill row
  const [form, setForm] = useState(EMPTY)
  const [formError, setFormError] = useState('')
  const [saving, setSaving] = useState(false)
  const [toDelete, setToDelete] = useState(null)

  const refresh = () => skills.reload()
  const openNew = (skill = EMPTY.skill) => { setForm({ ...EMPTY, skill }); setFormError(''); setEditing('new') }
  // An assumed level is pre-filled with the Intermediate it currently counts as, so confirming it is one click on Save.
  const openEdit = (row) => { setForm({ skill: { skill_id: row.skill_id, label: row.label }, level: row.level_assumed ? 'intermediate' : (row.level_input || String(row.level)), years: row.years ?? '', notes: row.notes || '' }); setFormError(''); setEditing(row) }

  const save = async (e) => {
    e.preventDefault(); setFormError('')
    if (editing === 'new' && !form.skill.label.trim()) { setFormError('Choose a skill or type its name.'); return }
    setSaving(true)
    try {
      const common = { level: form.level.trim() || null, years: form.years === '' ? null : Number(form.years), notes: form.notes.trim() || null }
      const saved = editing === 'new'
        ? await meApi.addSkill({ ...common, skill_id: form.skill.skill_id, label: form.skill.skill_id ? null : form.skill.label.trim() })
        : await meApi.updateSkill(editing.id, common)
      toast.success(saved.level_assumed ? `${saved.label} saved at Intermediate - set your level whenever you like` : `${saved.label} saved - read as ${saved.level_label} (${saved.level}/5)`)
      setEditing(null); refresh()
    } catch (err) { setFormError(extractErrorMessage(err)) } finally { setSaving(false) }
  }
  const remove = async () => {
    setSaving(true)
    try { await meApi.deleteSkill(toDelete.id); toast.success('Skill removed'); setToDelete(null); refresh() }
    catch (err) { toast.error(extractErrorMessage(err)) } finally { setSaving(false) }
  }

  const rows = skills.data || []
  const unconfirmed = rows.filter((r) => r.level_assumed)
  return (
    <>
      <PageHeader title="Skills" subtitle="Add what you can do and how well, in whatever words or numbers you like - it is read into a 1-5 scale and shown back to you."
        action={<Button icon={Plus} onClick={() => openNew()}>Add skill</Button>} />
      {unconfirmed.length > 0 && (
        <div className="mb-6 flex items-start gap-3 border-l-4 border-accent pl-4 py-1 text-sm" role="status">
          <FileText size={18} className="text-accent mt-0.5 shrink-0" />
          <p className="text-ink-muted"><span className="font-medium text-ink">{unconfirmed.length} skill{unconfirmed.length === 1 ? '' : 's'} added from your documents</span> at Intermediate. They already count for matching - open one and save to set your own level whenever you are ready.</p>
        </div>
      )}
      <Card>
        {skills.loading ? <LoadingState /> : skills.error ? <ErrorState message={skills.error} onRetry={skills.reload} /> : rows.length === 0 ? (
          <EmptyState title="No skills yet" description="Employers match on skills, so start with the three you are strongest at." action={<Button icon={Plus} onClick={() => openNew()}>Add your first skill</Button>} />
        ) : (
          <ul className="divide-y divide-border -my-2">
            {rows.map((row) => (
              <li key={row.id} className="py-3 flex items-start justify-between gap-4">
                <div className="min-w-0">
                  <div className="flex items-center gap-2 flex-wrap">
                    <span className="font-medium text-ink">{row.label}</span>
                    <Badge tone={EVIDENCE[row.evidence].tone}>{EVIDENCE[row.evidence].label}</Badge>
                    {row.level_assumed && <Badge tone="mid">Level not set · Intermediate assumed</Badge>}
                    {row.category && <span className="text-xs text-ink-faint">{row.category}</span>}
                  </div>
                  <div className="mt-1 flex items-center gap-3 flex-wrap"><LevelDots level={row.level} />{row.years != null && <span className="text-xs text-ink-muted">{row.years} yrs</span>}</div>
                  {row.level_interpretation && <p className="text-xs text-ink-faint mt-1">{row.level_assumed || !row.level_input ? row.level_interpretation : `You wrote "${row.level_input}" → ${row.level_interpretation}`}</p>}
                  {row.notes && <p className="text-sm text-ink-muted mt-1">{row.notes}</p>}
                </div>
                <div className="flex gap-1 shrink-0">
                  <button className="p-2 rounded-lg text-ink-muted hover:text-ink hover:bg-surface-alt" aria-label={`Edit ${row.label}`} onClick={() => openEdit(row)}><Pencil size={15} /></button>
                  <button className="p-2 rounded-lg text-ink-muted hover:text-match-low hover:bg-match-low/10" aria-label={`Remove ${row.label}`} onClick={() => setToDelete(row)}><Trash2 size={15} /></button>
                </div>
              </li>
            ))}
          </ul>
        )}
      </Card>
      <p className="text-xs text-ink-faint mt-3">Skills found in your documents are added automatically. Skills come from the ESCO and O*NET catalogues. A skill with a document attached to it, or mentioned in one of your documents, counts for more than a self-declared one.</p>

      <Modal open={!!editing} onClose={() => setEditing(null)} title={editing === 'new' ? 'Add a skill' : `Edit ${editing?.label}`}>
        <form onSubmit={save} className="flex flex-col gap-4" noValidate>
          {formError && <div role="alert" className="bg-match-low/10 border border-match-low/20 text-match-low text-sm rounded-lg px-3 py-2">{formError}</div>}
          {editing === 'new' && <Field label="Skill" required><SkillPicker value={form.skill} onChange={(skill) => setForm((f) => ({ ...f, skill }))} autoFocus /></Field>}
          <Field label="Your level" hint={`Optional - left blank it counts as Intermediate. ${LEVEL_EXAMPLES}`}><LevelInput value={form.level} onChange={(level) => setForm((f) => ({ ...f, level }))} aria-label="Your level" /></Field>
          <div className="grid grid-cols-2 gap-4">
            <Field label="Years using it"><Input type="number" min="0" max="70" step="0.5" value={form.years} onChange={(e) => setForm((f) => ({ ...f, years: e.target.value }))} /></Field>
          </div>
          <Field label="Notes" hint="What you built or did with it"><Input value={form.notes} maxLength={500} onChange={(e) => setForm((f) => ({ ...f, notes: e.target.value }))} /></Field>
          <div className="flex justify-end gap-2"><Button type="button" variant="secondary" onClick={() => setEditing(null)}>Cancel</Button><Button type="submit" loading={saving}>Save</Button></div>
        </form>
      </Modal>
      <ConfirmModal open={!!toDelete} title="Remove this skill?" message={`${toDelete?.label} will be removed from your profile. Documents stay.`} confirmLabel="Remove" danger loading={saving} onConfirm={remove} onClose={() => setToDelete(null)} />
    </>
  )
}
