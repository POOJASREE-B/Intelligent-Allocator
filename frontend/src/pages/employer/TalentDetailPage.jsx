import React from 'react'
import { useParams, Link } from 'react-router-dom'
import { Download, Mail, Clock, MapPin } from 'lucide-react'
import { employerApi } from '../../api/employer'
import { downloadFile, extractErrorMessage } from '../../api/client'
import { useLoader } from '../../hooks'
import { useToast } from '../../context/ToastContext'
import PageHeader from '../../components/ui/PageHeader'
import { Card, CardHeader } from '../../components/ui/Card'
import Avatar from '../../components/ui/Avatar'
import Badge from '../../components/ui/Badge'
import UtilizationBar from '../../components/ui/UtilizationBar'
import { LoadingState, ErrorState } from '../../components/ui/States'
import LevelDots from '../../components/skills/LevelDots'
import { DOCUMENT_KIND, EVIDENCE } from '../../utils/enums'
import { formatDate } from '../../utils/format'

export default function TalentDetailPage() {
  const { id } = useParams()
  const toast = useToast()
  const { data, error, loading, reload } = useLoader(() => employerApi.employee(id), [id])
  if (loading) return <LoadingState />
  if (error) return <ErrorState message={error} onRetry={reload} />
  const e = data
  const used = e.availability.weekly_capacity_hours ? Math.round((e.availability.committed_hours / e.availability.weekly_capacity_hours) * 100) : 0
  const download = (doc) => downloadFile(`/api/employees/${e.id}/documents/${doc.id}/download`, doc.original_filename).catch((err) => toast.error(extractErrorMessage(err)))

  return (
    <>
      <PageHeader title={e.full_name} subtitle={e.headline} breadcrumb={<Link to="/talent" className="text-sm text-ink-muted hover:text-ink">← Talent directory</Link>} />
      <div className="grid lg:grid-cols-3 gap-6 items-start">
        <div className="flex flex-col gap-6">
          <Card>
            <div className="flex items-center gap-3 mb-4"><Avatar name={e.full_name} size="lg" /><div className="text-sm text-ink-muted">
              {e.location && <p className="flex items-center gap-1.5"><MapPin size={13} /> {e.location}</p>}
              {e.years_experience != null && <p>{e.years_experience} years of experience</p>}
            </div></div>
            {e.bio && <p className="text-sm text-ink-muted whitespace-pre-line">{e.bio}</p>}
            {e.interests.length > 0 && <div className="flex flex-wrap gap-1.5 mt-4">{e.interests.map((i) => <Badge key={i} tone="accent">{i}</Badge>)}</div>}
            <div className="mt-4 pt-4 border-t border-border text-sm">
              {e.email ? <a href={`mailto:${e.email}`} className="flex items-center gap-2 text-accent font-medium"><Mail size={15} /> {e.email}</a>
                : <p className="text-xs text-ink-faint">Contact details are shown once this person accepts one of your requests.</p>}
            </div>
          </Card>
          <Card>
            <CardHeader title="Availability" />
            <p className="text-sm text-ink-muted flex items-center gap-2 mb-2"><Clock size={14} /> {e.availability.available_hours} of {e.availability.weekly_capacity_hours} h/week free{e.availability.available_from ? ` · from ${formatDate(e.availability.available_from)}` : ''}</p>
            <UtilizationBar percent={used} />
          </Card>
        </div>
        <div className="lg:col-span-2 flex flex-col gap-6">
          <Card>
            <CardHeader title={`Skills (${e.skills.length})`} />
            {e.skills.length === 0 ? <p className="text-sm text-ink-muted">No skills listed yet.</p> : (
              <ul className="divide-y divide-border -my-2">{e.skills.map((s) => (
                <li key={s.id} className="py-3">
                  <div className="flex items-center justify-between gap-3 flex-wrap"><span className="font-medium text-ink">{s.label}</span><Badge tone={EVIDENCE[s.evidence].tone}>{EVIDENCE[s.evidence].label}</Badge></div>
                  <div className="mt-1 flex items-center gap-3"><LevelDots level={s.level} />{s.years != null && <span className="text-xs text-ink-muted">{s.years} yrs</span>}</div>
                  {s.notes && <p className="text-sm text-ink-muted mt-1">{s.notes}</p>}
                </li>
              ))}</ul>
            )}
          </Card>
          <Card>
            <CardHeader title="Shared documents" />
            {e.documents.length === 0 ? <p className="text-sm text-ink-muted">Nothing shared.</p> : (
              <ul className="divide-y divide-border -my-2">{e.documents.map((d) => (
                <li key={d.id} className="py-3 flex items-center justify-between gap-3">
                  <div className="min-w-0"><p className="font-medium text-ink truncate">{d.title}</p><p className="text-xs text-ink-faint">{DOCUMENT_KIND[d.kind]} · {d.original_filename} · {formatDate(d.uploaded_at)}</p></div>
                  <button className="p-2 rounded-lg text-ink-muted hover:text-ink hover:bg-surface-alt" aria-label={`Download ${d.title}`} onClick={() => download(d)}><Download size={16} /></button>
                </li>
              ))}</ul>
            )}
          </Card>
        </div>
      </div>
    </>
  )
}
