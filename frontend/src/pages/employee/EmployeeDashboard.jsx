import React from 'react'
import { Link } from 'react-router-dom'
import { Wrench, FileText, Inbox, Briefcase, Clock, CheckCircle2, Circle } from 'lucide-react'
import { meApi } from '../../api/me'
import { useLoader } from '../../hooks'
import { useAuth } from '../../context/AuthContext'
import PageHeader from '../../components/ui/PageHeader'
import StatCard from '../../components/ui/StatCard'
import { Card, CardHeader } from '../../components/ui/Card'
import { LoadingState, ErrorState } from '../../components/ui/States'
import { formatDate } from '../../utils/format'
import UtilizationBar from '../../components/ui/UtilizationBar'

export default function EmployeeDashboard() {
  const { user } = useAuth()
  const { data, error, loading, reload } = useLoader(meApi.summary)
  const commitments = useLoader(meApi.allocations)
  if (loading) return <LoadingState />
  if (error) return <ErrorState message={error} onRetry={reload} />
  const { profile, pending_requests: pending, active_allocations: active } = data
  const availability = profile.availability
  const used = availability.weekly_capacity_hours ? Math.round((availability.committed_hours / availability.weekly_capacity_hours) * 100) : 0
  const steps = [
    { done: !!profile.headline, label: 'Add a headline and short bio', to: '/profile' },
    { done: profile.skill_count > 0 && !profile.unset_level_count, label: profile.unset_level_count ? `Set your level on ${profile.unset_level_count} skill${profile.unset_level_count > 1 ? 's' : ''} found in your documents` : 'Add the skills you have, with a level in any format', to: '/skills' },
    { done: profile.document_count > 0, label: 'Upload a resume, certificate or other proof', to: '/documents' },
  ]
  return (
    <>
      <PageHeader title={`Hello, ${user.full_name.split(' ')[0]}`} subtitle="Keep your profile current - employers find you by your skills and your free hours." />
      <div className="grid sm:grid-cols-2 xl:grid-cols-4 gap-4 mb-6">
        <StatCard label="Skills" value={profile.skill_count} icon={Wrench} />
        <StatCard label="Documents" value={profile.document_count} icon={FileText} />
        <StatCard label="Requests waiting" value={pending} icon={Inbox} tone={pending ? 'mid' : 'default'} />
        <StatCard label="Active allocations" value={active} icon={Briefcase} tone="high" />
      </div>
      <div className="grid lg:grid-cols-2 gap-6">
        <Card>
          <CardHeader title="Availability" subtitle={profile.open_to_work ? 'Visible to employers' : 'Hidden from employers (turn on in your profile)'} />
          <div className="flex items-center gap-2 text-sm text-ink-muted mb-3"><Clock size={15} /> {availability.available_hours} of {availability.weekly_capacity_hours} hours per week free</div>
          <UtilizationBar percent={used} />
          <p className="text-xs text-ink-faint mt-3">Asking does not use your hours. They are committed only when you accept.</p>
          <Link to="/profile" className="inline-block mt-3 text-sm font-medium text-accent hover:text-accent-hover">Change availability</Link>
          {(commitments.data || []).filter((a) => a.status === 'ACCEPTED').length > 0 && (
            <div className="mt-5">
              <h4 className="text-sm font-semibold text-ink mb-1.5">Your hours are held by</h4>
              <ul className="text-sm text-ink-muted space-y-1">
                {commitments.data.filter((a) => a.status === 'ACCEPTED').map((a) => (
                  <li key={a.id}><Link to={`/plans/${a.id}`} className="text-ink hover:text-accent">{a.problem_title}</Link>: {a.hours_per_week} h/week, {a.end_date ? `free again after ${formatDate(a.end_date)}` : 'until the employer completes it'}</li>
                ))}
              </ul>
            </div>
          )}
        </Card>
        <Card>
          <CardHeader title="Complete your profile" />
          <ul className="space-y-2.5">
            {steps.map((step) => (
              <li key={step.label}>
                <Link to={step.to} className="flex items-center gap-2.5 text-sm text-ink hover:text-accent">
                  {step.done ? <CheckCircle2 size={17} className="text-match-high shrink-0" /> : <Circle size={17} className="text-ink-faint shrink-0" />}
                  <span className={step.done ? 'text-ink-muted line-through' : ''}>{step.label}</span>
                </Link>
              </li>
            ))}
          </ul>
          {pending > 0 && <Link to="/requests" className="inline-block mt-4 text-sm font-semibold text-accent hover:text-accent-hover">You have {pending} request{pending > 1 ? 's' : ''} to answer</Link>}
        </Card>
      </div>
    </>
  )
}
