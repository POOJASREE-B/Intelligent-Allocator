import React, { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { Search, X, Users, Clock } from 'lucide-react'
import { employerApi } from '../../api/employer'
import { useDebounced } from '../../hooks'
import PageHeader from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { Field, Input, Select } from '../../components/ui/FormControls'
import Avatar from '../../components/ui/Avatar'
import Pagination from '../../components/ui/Pagination'
import { LoadingState, ErrorState, EmptyState } from '../../components/ui/States'
import SkillPicker from '../../components/skills/SkillPicker'
import LevelDots from '../../components/skills/LevelDots'
import { LEVELS } from '../../utils/enums'

export default function TalentPage() {
  const navigate = useNavigate()
  const [q, setQ] = useState('')
  const [skills, setSkills] = useState([])                // [{skill_id, label}]
  const [picker, setPicker] = useState({ skill_id: null, label: '' })
  const [minLevel, setMinLevel] = useState('3')
  const [minHours, setMinHours] = useState('')
  const [sort, setSort] = useState('name')
  const [page, setPage] = useState(1)
  const [state, setState] = useState({ loading: true, error: '', data: null })
  const debouncedQ = useDebounced(q, 300)

  useEffect(() => { setPage(1) }, [debouncedQ, skills, minLevel, minHours, sort])
  useEffect(() => {
    let cancelled = false
    setState((s) => ({ ...s, loading: true, error: '' }))
    employerApi.directory({
      q: debouncedQ.trim() || undefined, skill: skills.map((s) => s.skill_id), min_level: skills.length ? minLevel : undefined,
      min_available_hours: minHours === '' ? undefined : Number(minHours), sort, page, size: 12,
    }).then((data) => { if (!cancelled) setState({ loading: false, error: '', data }) })
      .catch((err) => { if (!cancelled) setState({ loading: false, error: err?.response?.data?.detail || err.message, data: null }) })
    return () => { cancelled = true }
  }, [debouncedQ, skills, minLevel, minHours, sort, page])

  const addSkill = (skill) => {
    if (skill.skill_id && !skills.some((s) => s.skill_id === skill.skill_id)) { setSkills((c) => [...c, skill]); setPicker({ skill_id: null, label: '' }) }
    else setPicker(skill)
  }
  const data = state.data

  return (
    <>
      <PageHeader title="Talent directory" subtitle="Everyone who is open to work, with their skills and free hours." />
      <Card className="mb-6">
        <div className="grid md:grid-cols-2 xl:grid-cols-4 gap-4">
          <Field label="Search"><div className="relative"><Search size={15} className="absolute left-3 top-1/2 -translate-y-1/2 text-ink-faint" /><Input aria-label="Search" className="pl-9" value={q} onChange={(e) => setQ(e.target.value)} placeholder="Name, headline, skill, place" /></div></Field>
          <Field label="Must have skill"><SkillPicker value={picker} onChange={addSkill} placeholder="Pick a skill to require" aria-label="Must have skill" /></Field>
          <Field label="Free hours at least"><Input type="number" min="0" max="80" value={minHours} onChange={(e) => setMinHours(e.target.value)} placeholder="any" /></Field>
          <Field label="Sort by"><Select value={sort} onChange={(e) => setSort(e.target.value)} aria-label="Sort by"><option value="name">Name</option><option value="available">Most free hours</option><option value="experience">Most experience</option></Select></Field>
        </div>
        {skills.length > 0 && (
          <div className="flex items-center gap-3 flex-wrap mt-4">
            {skills.map((s) => <span key={s.skill_id} className="inline-flex items-center gap-1.5 text-sm px-2.5 py-1 rounded-full bg-accent-light text-accent">{s.label}<button type="button" aria-label={`Remove ${s.label}`} onClick={() => setSkills((c) => c.filter((x) => x.skill_id !== s.skill_id))}><X size={13} /></button></span>)}
            <label className="text-sm text-ink-muted flex items-center gap-2">at level <Select aria-label="Minimum level" className="!w-auto !py-1" value={minLevel} onChange={(e) => setMinLevel(e.target.value)}>{LEVELS.map((l) => <option key={l.value} value={l.value}>{l.value} · {l.label}</option>)}</Select> or higher</label>
          </div>
        )}
      </Card>
      {state.loading && !data ? <LoadingState /> : state.error ? <ErrorState message={state.error} /> : data.items.length === 0 ? <Card><EmptyState icon={Users} title="Nobody matches these filters" description="Relax a filter, or ask people to complete their profiles." /></Card> : (
        <>
          <p className="text-sm text-ink-muted mb-3">{data.total} {data.total === 1 ? 'person' : 'people'}</p>
          <div className="grid md:grid-cols-2 xl:grid-cols-3 gap-4">
            {data.items.map((p) => (
              <button type="button" key={p.id} onClick={() => navigate(`/talent/${p.id}`)} className="text-left">
                <Card className="h-full hover:border-accent transition-colors">
                  <div className="flex items-start gap-3">
                    <Avatar name={p.full_name} />
                    <div className="min-w-0"><p className="font-display font-semibold text-ink truncate">{p.full_name}</p>{p.headline && <p className="text-sm text-ink-muted truncate">{p.headline}</p>}<p className="text-xs text-ink-faint">{[p.location, p.years_experience != null ? `${p.years_experience} yrs` : null].filter(Boolean).join(' · ')}</p></div>
                  </div>
                  <div className="mt-3 flex flex-col gap-1">{p.top_skills.map((s) => <div key={s.label} className="flex items-center justify-between text-sm"><span className="text-ink">{s.label}</span><LevelDots level={s.level} showLabel={false} /></div>)}</div>
                  <p className="text-xs text-ink-muted mt-3 flex items-center gap-1.5"><Clock size={13} /> {p.availability.available_hours} of {p.availability.weekly_capacity_hours} h/week free · {p.skill_count} skills</p>
                </Card>
              </button>
            ))}
          </div>
          <Pagination page={data.page} size={data.size} total={data.total} onPageChange={setPage} />
        </>
      )}
    </>
  )
}
