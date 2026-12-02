import React, { useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { Lock, Unlock, Trash2 } from 'lucide-react'
import { employerApi } from '../../api/employer'
import { extractErrorMessage } from '../../api/client'
import { useLoader } from '../../hooks'
import { useToast } from '../../context/ToastContext'
import PageHeader from '../../components/ui/PageHeader'
import { Card, CardHeader } from '../../components/ui/Card'
import Badge from '../../components/ui/Badge'
import Button from '../../components/ui/Button'
import Modal from '../../components/ui/Modal'
import ConfirmModal from '../../components/ui/ConfirmModal'
import { Field, Input } from '../../components/ui/FormControls'
import { LoadingState, ErrorState, EmptyState } from '../../components/ui/States'
import MatchCard from '../../components/matching/MatchCard'
import RankingNote from '../../components/matching/RankingNote'
import BlueprintPanel from '../../components/blueprint/BlueprintPanel'
import AllocationList from '../../components/matching/AllocationList'
import { PROBLEM_STATUS, levelLabel } from '../../utils/enums'
import { formatDate } from '../../utils/format'

export default function ProblemDetailPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  const toast = useToast()
  const [includeUnavailable, setIncludeUnavailable] = useState(false)
  const problem = useLoader(() => employerApi.problem(id), [id])
  const matches = useLoader(() => employerApi.matches(id, { limit: 30, include_unavailable: includeUnavailable }), [id, includeUnavailable])
  const blueprint = useLoader(() => employerApi.blueprint(id), [id])
  const allocations = useLoader(() => employerApi.problemAllocations(id), [id])
  const [asking, setAsking] = useState(null)
  const [hours, setHours] = useState('')
  const [busy, setBusy] = useState(false)
  const [confirmDelete, setConfirmDelete] = useState(false)

  const refresh = () => { problem.reload(); matches.reload(); allocations.reload() }
  const openAsk = (match) => { setAsking(match); setHours(String(problem.data.hours_per_week)) }
  const ask = async () => {
    setBusy(true)
    try { await employerApi.allocate(id, { employee_id: asking.employee_id, hours_per_week: Number(hours) }); toast.success(`Asked ${asking.full_name} to join`); setAsking(null); refresh() }
    catch (err) { toast.error(extractErrorMessage(err)) } finally { setBusy(false) }
  }
  const setStatus = async (status) => {
    try { await employerApi.updateProblem(id, { status }); refresh() } catch (err) { toast.error(extractErrorMessage(err)) }
  }
  const remove = async () => {
    setBusy(true)
    try { await employerApi.deleteProblem(id); toast.success('Problem deleted'); navigate('/problems') }
    catch (err) { toast.error(extractErrorMessage(err)); setConfirmDelete(false) } finally { setBusy(false) }
  }

  if (problem.loading) return <LoadingState />
  if (problem.error) return <ErrorState message={problem.error} onRetry={problem.reload} />
  const p = problem.data
  const status = PROBLEM_STATUS[p.status]

  return (
    <>
      <PageHeader title={p.title} subtitle={`${p.accepted}/${p.team_size} joined · ${p.hours_per_week} h/week each${p.start_date ? ` · from ${formatDate(p.start_date)}` : ''}${p.end_date ? ` to ${formatDate(p.end_date)}` : ''}`}
        action={<>
          <Badge tone={status.tone}>{status.label}</Badge>
          {p.status === 'CLOSED' ? <Button variant="secondary" icon={Unlock} onClick={() => setStatus('OPEN')}>Reopen</Button> : <Button variant="secondary" icon={Lock} onClick={() => setStatus('CLOSED')}>Close</Button>}
          <Button variant="danger" icon={Trash2} onClick={() => setConfirmDelete(true)}>Delete</Button>
        </>} />
      <div className="grid xl:grid-cols-3 gap-6 items-start">
        <div className="xl:col-span-1 flex flex-col gap-6">
          <Card>
            <CardHeader title="Description" />
            <p className="text-sm text-ink-muted whitespace-pre-line">{p.description}</p>
          </Card>
          <Card>
            <CardHeader title="Required skills" />
            {p.requirements.length === 0 ? <p className="text-sm text-ink-muted">None chosen - skills are inferred from the description.</p> : (
              <ul className="divide-y divide-border -my-2">{p.requirements.map((r) => (
                <li key={r.id} className="py-2 flex items-center justify-between gap-3 text-sm"><span className="text-ink">{r.label}</span><span className="text-xs text-ink-muted">{r.importance === 'MUST' ? 'Must' : 'Nice'} · {levelLabel(r.min_level)}</span></li>
              ))}</ul>
            )}
          </Card>
          {blueprint.data && <BlueprintPanel blueprint={blueprint.data} />}
        </div>
        <div className="xl:col-span-2 flex flex-col gap-6">
          <div>
            <div className="flex items-center justify-between gap-3 mb-3 flex-wrap">
              <h2 className="font-display font-semibold text-ink">Ranked people</h2>
              <label className="flex items-center gap-2 text-sm text-ink-muted cursor-pointer"><input type="checkbox" className="accent-[rgb(var(--color-accent))]" checked={includeUnavailable} onChange={(e) => setIncludeUnavailable(e.target.checked)} /> Include people without enough free hours</label>
            </div>
            {matches.loading ? <LoadingState /> : matches.error ? <ErrorState message={matches.error} onRetry={matches.reload} /> : matches.data.results.length === 0
              ? <Card><EmptyState title="Nobody fits yet" description="Nobody has the free hours for this problem. Include unavailable people to see who would otherwise fit." /></Card> : (
                <div className="flex flex-col gap-3">
                  <p className="text-xs text-ink-muted">{matches.data.eligible_candidates} of {matches.data.total_candidates} people have enough free hours.</p>
                  <RankingNote model={matches.data.ranking_model} />
                  {matches.data.results.map((m, i) => <MatchCard key={m.employee_id} match={m} rank={i + 1} onOpen={() => navigate(`/talent/${m.employee_id}`)} onAllocate={p.status === 'CLOSED' ? undefined : openAsk} allocating={busy} rankingKind={matches.data.ranking_model?.kind} />)}
                </div>
              )}
          </div>
          <div>
            <h2 className="font-display font-semibold text-ink mb-3">Requests for this problem</h2>
            <Card><AllocationList loader={allocations} onChanged={refresh} hideProblem /></Card>
          </div>
        </div>
      </div>

      <Modal open={!!asking} onClose={() => setAsking(null)} title={`Ask ${asking?.full_name} to join`} width="max-w-md">
        <div className="flex flex-col gap-4">
          <Field label="Hours per week" hint={`${asking?.availability.available_hours} h/week are free. Their hours are committed only if they accept.`}><Input type="number" min="1" max="80" value={hours} onChange={(e) => setHours(e.target.value)} /></Field>
          <div className="flex justify-end gap-2"><Button variant="secondary" onClick={() => setAsking(null)}>Cancel</Button><Button loading={busy} onClick={ask}>Send request</Button></div>
        </div>
      </Modal>
      <ConfirmModal open={confirmDelete} title="Delete this problem?" message="The problem and its history are removed. You must cancel open requests and active allocations first." confirmLabel="Delete" danger loading={busy} onConfirm={remove} onClose={() => setConfirmDelete(false)} />
    </>
  )
}
