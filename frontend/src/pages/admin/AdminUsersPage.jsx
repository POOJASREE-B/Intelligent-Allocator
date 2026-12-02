import React, { useState } from 'react'
import { Search } from 'lucide-react'
import { adminApi } from '../../api/admin'
import { extractErrorMessage } from '../../api/client'
import { useDebounced, useLoader } from '../../hooks'
import { useAuth } from '../../context/AuthContext'
import { useToast } from '../../context/ToastContext'
import PageHeader from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import { Input, Select } from '../../components/ui/FormControls'
import DataTable from '../../components/ui/DataTable'
import Pagination from '../../components/ui/Pagination'
import Badge from '../../components/ui/Badge'
import Button from '../../components/ui/Button'
import ConfirmModal from '../../components/ui/ConfirmModal'
import { ErrorState } from '../../components/ui/States'
import { utcDateTime } from '../../utils/format'

const SIZE = 25
const ROLE = { EMPLOYEE: 'Employee', EMPLOYER: 'Employer', ADMIN: 'Administrator' }

export default function AdminUsersPage() {
  const { user: me } = useAuth()
  const toast = useToast()
  const [q, setQ] = useState('')
  const [role, setRole] = useState('')
  const [active, setActive] = useState('')
  const [page, setPage] = useState(1)
  const [target, setTarget] = useState(null)
  const [busy, setBusy] = useState(false)
  const [reset, setReset] = useState(null)
  const query = useDebounced(q.trim())
  const list = useLoader(() => adminApi.users({ q: query, role, active, page, size: SIZE }), [query, role, active, page])

  const change = (setter) => (e) => { setter(e.target.value); setPage(1) }
  const apply = async () => {
    setBusy(true)
    try {
      if (target.is_active) await adminApi.deactivate(target.id); else await adminApi.reactivate(target.id)
      toast.success(target.is_active ? 'Account deactivated' : 'Account reactivated')
      setTarget(null); list.reload()
    } catch (err) { toast.error(extractErrorMessage(err)); setTarget(null) } finally { setBusy(false) }
  }

  const doReset = async () => {
    setBusy(true)
    try { await adminApi.resetTwoFactor(reset.id); toast.success('Two-factor authentication reset'); list.reload() }
    catch (err) { toast.error(extractErrorMessage(err)) } finally { setBusy(false); setReset(null) }
  }

  const columns = [
    { key: 'full_name', header: 'Name', render: (u) => <div className="min-w-0"><p className="font-medium text-ink truncate">{u.full_name}</p><p className="text-xs text-ink-faint truncate">{u.email}</p></div> },
    { key: 'role', header: 'Role', render: (u) => ROLE[u.role] },
    { key: 'is_active', header: 'Status', render: (u) => <Badge tone={u.is_active ? 'high' : 'low'}>{u.is_active ? 'Active' : 'Deactivated'}</Badge> },
    { key: 'last_login_at', header: 'Last sign-in', render: (u) => utcDateTime(u.last_login_at) },
    { key: 'created_at', header: 'Created', render: (u) => utcDateTime(u.created_at) },
    { key: 'actions', header: '', sticky: true, render: (u) => (u.role === 'ADMIN' || u.id === me.id) ? null : (
      <div className="flex gap-2">
        {u.two_factor && <Button size="sm" variant="secondary" onClick={() => setReset(u)}>Reset 2FA</Button>}
        <Button size="sm" variant={u.is_active ? 'danger' : 'secondary'} onClick={() => setTarget(u)}>{u.is_active ? 'Deactivate' : 'Reactivate'}</Button>
      </div>) },
  ]

  return (
    <div>
      <PageHeader title="Accounts" subtitle="Deactivating an account signs it out at once and blocks sign-in until it is reactivated. Data is kept." />
      <Card>
        <div className="flex gap-3 flex-wrap mb-4">
          <div className="relative flex-1 min-w-[14rem]"><Search size={15} className="absolute left-3 top-1/2 -translate-y-1/2 text-ink-faint" aria-hidden="true" /><Input aria-label="Search accounts" className="pl-9" placeholder="Search name or email" value={q} onChange={change(setQ)} maxLength={100} /></div>
          <Select aria-label="Role" value={role} onChange={change(setRole)} className="!w-auto"><option value="">All roles</option><option value="EMPLOYEE">Employees</option><option value="EMPLOYER">Employers</option><option value="ADMIN">Administrators</option></Select>
          <Select aria-label="Status" value={active} onChange={change(setActive)} className="!w-auto"><option value="">Any status</option><option value="true">Active</option><option value="false">Deactivated</option></Select>
        </div>
        {list.error ? <ErrorState message={list.error} onRetry={list.reload} /> : (
          <>
            <DataTable columns={columns} rows={list.data?.items} isLoading={list.loading && !list.data} emptyTitle="No accounts match" emptyDescription="Try a different search or filter." />
            {list.data && <Pagination page={list.data.page} size={list.data.size} total={list.data.total} onPageChange={setPage} />}
          </>
        )}
      </Card>
      <ConfirmModal open={!!reset} onClose={() => setReset(null)} loading={busy} danger onConfirm={doReset} title="Reset two-factor authentication?" confirmLabel="Reset"
        message={reset ? `${reset.full_name} (${reset.email}) is signed out everywhere and can sign in with the password alone until they set up two-factor again. Only do this after confirming who is asking.` : ''} />
      <ConfirmModal open={!!target} onClose={() => setTarget(null)} loading={busy} danger={target?.is_active} onConfirm={apply}
        title={target?.is_active ? 'Deactivate this account?' : 'Reactivate this account?'}
        confirmLabel={target?.is_active ? 'Deactivate' : 'Reactivate'}
        message={target ? (target.is_active ? `${target.full_name} (${target.email}) will be signed out immediately and cannot sign in until reactivated.` : `${target.full_name} (${target.email}) will be able to sign in again.`) : ''} />
    </div>
  )
}
