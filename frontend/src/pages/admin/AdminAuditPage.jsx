import React, { useState } from 'react'
import { adminApi } from '../../api/admin'
import { useDebounced, useLoader } from '../../hooks'
import PageHeader from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { Input, Select } from '../../components/ui/FormControls'
import DataTable from '../../components/ui/DataTable'
import Pagination from '../../components/ui/Pagination'
import Badge from '../../components/ui/Badge'
import { ErrorState } from '../../components/ui/States'
import { utcDateTime } from '../../utils/format'

const SIZE = 50
const TONE = { ok: 'high', denied: 'mid', failed: 'low' }

export default function AdminAuditPage() {
  const [action, setAction] = useState('')
  const [actor, setActor] = useState('')
  const [outcome, setOutcome] = useState('')
  const [page, setPage] = useState(1)
  const a = useDebounced(action.trim())
  const w = useDebounced(actor.trim())
  const list = useLoader(() => adminApi.audit({ action: a, actor: w, outcome, page, size: SIZE }), [a, w, outcome, page])
  const change = (setter) => (e) => { setter(e.target.value); setPage(1) }

  const columns = [
    { key: 'created_at', header: 'When', className: 'whitespace-nowrap', render: (r) => utcDateTime(r.created_at) },
    { key: 'actor_email', header: 'Who', render: (r) => <div className="min-w-0"><p className="text-ink truncate">{r.actor_email || <span className="text-ink-faint">anonymous / erased</span>}</p>{r.actor_role && <p className="text-xs text-ink-faint">{r.actor_role.toLowerCase()}</p>}</div> },
    { key: 'action', header: 'Action', render: (r) => <code className="text-xs">{r.action}</code> },
    { key: 'outcome', header: 'Result', render: (r) => <Badge tone={TONE[r.outcome] || 'neutral'}>{r.outcome}</Badge> },
    { key: 'target', header: 'Target', render: (r) => (r.target_type ? `${r.target_type} #${r.target_id}` : '—') },
    { key: 'ip', header: 'From', render: (r) => <span className="text-xs text-ink-muted">{r.ip || '—'}</span> },
    { key: 'request_id', header: 'Request id', render: (r) => <code className="text-xs text-ink-faint" title="Matches X-Request-ID and the server log">{(r.request_id || '').slice(0, 8)}</code> },
  ]

  return (
    <div>
      <PageHeader title="Audit trail" subtitle="Sign-ins, password changes, admin actions, document downloads by employers and more. Entries cannot be edited or deleted here." />
      <Card>
        <div className="flex gap-3 flex-wrap mb-4">
          <Input aria-label="Filter by action" className="flex-1 min-w-[12rem]" placeholder="Action starts with… (e.g. auth.login)" value={action} onChange={change(setAction)} maxLength={60} />
          <Input aria-label="Filter by person" className="flex-1 min-w-[12rem]" placeholder="Person's email contains…" value={actor} onChange={change(setActor)} maxLength={100} />
          <Select aria-label="Result" value={outcome} onChange={change(setOutcome)} className="!w-auto"><option value="">Any result</option><option value="ok">ok</option><option value="denied">denied</option><option value="failed">failed</option></Select>
        </div>
        {list.error ? <ErrorState message={list.error} onRetry={list.reload} /> : (
          <>
            <DataTable columns={columns} rows={list.data?.items} isLoading={list.loading && !list.data} emptyTitle="No matching entries" />
            {list.data && <Pagination page={list.data.page} size={list.data.size} total={list.data.total} onPageChange={setPage} />}
          </>
        )}
      </Card>
    </div>
  )
}
