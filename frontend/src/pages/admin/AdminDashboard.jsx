import React from 'react'
import { Link } from 'react-router-dom'
import { Users, ScrollText } from 'lucide-react'
import { adminApi } from '../../api/admin'
import { useLoader } from '../../hooks'
import PageHeader from '../../components/ui/PageHeader'
import StatCard from '../../components/ui/StatCard'
import { LoadingState, ErrorState } from '../../components/ui/States'

export default function AdminDashboard() {
  const { data, loading, error, reload } = useLoader(adminApi.summary)
  if (loading) return <LoadingState />
  if (error) return <ErrorState message={error} onRetry={reload} />
  return (
    <div>
      <PageHeader title="Overview" subtitle="Accounts and activity. Administrators manage accounts and read the audit trail; they cannot see CVs, documents or rankings." />
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
        <StatCard label="Employees" value={data.users.employee} />
        <StatCard label="Employers" value={data.users.employer} />
        <StatCard label="Administrators" value={data.users.admin} />
        <StatCard label="Deactivated" value={data.inactive_users} tone={data.inactive_users ? 'mid' : 'default'} />
        <StatCard label="New accounts, 7 days" value={data.new_users_7d} />
        <StatCard label="Problems posted" value={data.problems} />
        <StatCard label="Accepted assignments" value={data.accepted_allocations} trend={`of ${data.allocations} requests`} />
        <StatCard label="Failed sign-ins, 24 h" value={data.failed_logins_24h} tone={data.failed_logins_24h > 20 ? 'low' : data.failed_logins_24h ? 'mid' : 'default'} trend={`${data.denied_actions_24h} denied actions`} />
      </div>
      <div className="flex gap-3 mt-8 flex-wrap">
        <Link to="/admin/users" className="inline-flex items-center gap-2 text-sm font-semibold text-accent underline underline-offset-4"><Users size={16} />Manage accounts</Link>
        <Link to="/admin/audit" className="inline-flex items-center gap-2 text-sm font-semibold text-accent underline underline-offset-4"><ScrollText size={16} />Read the audit trail</Link>
      </div>
    </div>
  )
}
