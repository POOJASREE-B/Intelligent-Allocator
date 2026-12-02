import React, { useEffect, useState } from 'react'
import { Save } from 'lucide-react'
import { meApi } from '../../api/me'
import { extractErrorMessage } from '../../api/client'
import { useLoader, useUnsavedWarning } from '../../hooks'
import { useToast } from '../../context/ToastContext'
import PageHeader from '../../components/ui/PageHeader'
import { Card, CardHeader } from '../../components/ui/Card'
import { Field, Input, Textarea } from '../../components/ui/FormControls'
import Button from '../../components/ui/Button'
import { LoadingState, ErrorState } from '../../components/ui/States'
import UtilizationBar from '../../components/ui/UtilizationBar'

const toForm = (p) => ({
  full_name: p.full_name, headline: p.headline || '', bio: p.bio || '', location: p.location || '',
  years_experience: p.years_experience ?? '', interests: (p.interests || []).join(', '),
  weekly_capacity_hours: p.availability.weekly_capacity_hours, available_from: p.availability.available_from || '', open_to_work: p.open_to_work,
})

export default function ProfilePage() {
  const toast = useToast()
  const { data, error, loading, reload } = useLoader(meApi.profile)
  const [form, setForm] = useState(null)
  const [saving, setSaving] = useState(false)
  const [formError, setFormError] = useState('')
  useEffect(() => { if (data) setForm(toForm(data)) }, [data])
  useUnsavedWarning(!!form && !!data && JSON.stringify(form) !== JSON.stringify(toForm(data)))
  if (loading || !form) return error ? <ErrorState message={error} onRetry={reload} /> : <LoadingState />

  const set = (field) => (e) => setForm((f) => ({ ...f, [field]: e.target.type === 'checkbox' ? e.target.checked : e.target.value }))
  const submit = async (e) => {
    e.preventDefault(); setFormError(''); setSaving(true)
    try {
      await meApi.updateProfile({
        full_name: form.full_name.trim(), headline: form.headline.trim() || null, bio: form.bio.trim() || null, location: form.location.trim() || null,
        years_experience: form.years_experience === '' ? null : Number(form.years_experience),
        interests: form.interests.split(',').map((s) => s.trim()).filter(Boolean),
        weekly_capacity_hours: Number(form.weekly_capacity_hours), available_from: form.available_from || null, open_to_work: form.open_to_work,
      })
      toast.success('Profile saved'); reload()
    } catch (err) { setFormError(extractErrorMessage(err)) } finally { setSaving(false) }
  }
  const availability = data.availability
  const used = availability.weekly_capacity_hours ? Math.round((availability.committed_hours / availability.weekly_capacity_hours) * 100) : 0

  return (
    <>
      <PageHeader title="Profile & availability" subtitle={`Signed in as ${data.email}`} />
      <form onSubmit={submit} className="grid lg:grid-cols-3 gap-6">
        <Card className="lg:col-span-2 flex flex-col gap-4">
          <CardHeader title="About you" />
          {formError && <div role="alert" className="bg-match-low/10 border border-match-low/20 text-match-low text-sm rounded-lg px-3 py-2">{formError}</div>}
          <Field label="Full name" required><Input value={form.full_name} onChange={set('full_name')} maxLength={120} required /></Field>
          <Field label="Headline" hint="One line, e.g. Backend developer who likes data problems"><Input value={form.headline} onChange={set('headline')} maxLength={200} /></Field>
          <Field label="About" hint="Searched when employers describe a problem, so mention what you have worked on."><Textarea rows={5} value={form.bio} onChange={set('bio')} maxLength={5000} /></Field>
          <div className="grid sm:grid-cols-2 gap-4">
            <Field label="Location"><Input value={form.location} onChange={set('location')} maxLength={120} /></Field>
            <Field label="Years of experience"><Input type="number" min="0" max="70" step="0.5" value={form.years_experience} onChange={set('years_experience')} /></Field>
          </div>
          <Field label="Domains you are interested in" hint="Comma separated, e.g. healthcare, fintech, climate"><Input value={form.interests} onChange={set('interests')} /></Field>
        </Card>
        <Card className="flex flex-col gap-4 h-fit">
          <CardHeader title="Availability" />
          <Field label="Hours per week you can give to projects"><Input type="number" min="0" max="80" value={form.weekly_capacity_hours} onChange={set('weekly_capacity_hours')} /></Field>
          <div>
            <p className="text-xs text-ink-muted mb-1.5">{availability.committed_hours} h already committed · {availability.available_hours} h free</p>
            <UtilizationBar percent={used} />
          </div>
          <Field label="Free from" hint="Leave empty if you are free now"><Input type="date" value={form.available_from} onChange={set('available_from')} /></Field>
          <label className="flex items-start gap-2.5 text-sm text-ink cursor-pointer">
            <input type="checkbox" className="mt-1 accent-[rgb(var(--color-accent))]" checked={form.open_to_work} onChange={set('open_to_work')} />
            <span>Visible to employers<span className="block text-xs text-ink-muted">Turn off to disappear from searches and matches.</span></span>
          </label>
          <Button type="submit" icon={Save} loading={saving}>Save changes</Button>
        </Card>
      </form>
    </>
  )
}
