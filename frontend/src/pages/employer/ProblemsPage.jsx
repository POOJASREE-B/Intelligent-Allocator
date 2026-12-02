import React from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { FilePlus2, FolderKanban } from 'lucide-react'
import { employerApi } from '../../api/employer'
import { useLoader } from '../../hooks'
import PageHeader from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import DataTable from '../../components/ui/DataTable'
import Badge from '../../components/ui/Badge'
import Button from '../../components/ui/Button'
import { ErrorState, EmptyState } from '../../components/ui/States'
import { PROBLEM_STATUS } from '../../utils/enums'
import { formatDate } from '../../utils/format'

export default function ProblemsPage() {
  const navigate = useNavigate()
  const { data, error, loading, reload } = useLoader(employerApi.problems)
  const columns = [
    { key: 'title', header: 'Problem', render: (p) => <span className="font-medium text-ink">{p.title}</span> },
    { key: 'status', header: 'Status', render: (p) => <Badge tone={PROBLEM_STATUS[p.status].tone}>{PROBLEM_STATUS[p.status].label}</Badge> },
    { key: 'team', header: 'Team', render: (p) => `${p.accepted}/${p.team_size} joined${p.proposed ? ` · ${p.proposed} awaiting` : ''}` },
    { key: 'skills', header: 'Skills', render: (p) => <span className="text-ink-muted">{p.requirements.slice(0, 4).map((r) => r.label).join(', ') || 'inferred from text'}{p.requirements.length > 4 ? '…' : ''}</span> },
    { key: 'created_at', header: 'Posted', render: (p) => formatDate(p.created_at) },
  ]
  return (
    <>
      <PageHeader title="Problems" action={<Link to="/problems/new"><Button icon={FilePlus2}>Post a problem</Button></Link>} />
      <Card>
        {error ? <ErrorState message={error} onRetry={reload} /> : !loading && data.length === 0
          ? <EmptyState icon={FolderKanban} title="No problems yet" description="Post a problem to see who could solve it." action={<Link to="/problems/new"><Button icon={FilePlus2}>Post a problem</Button></Link>} />
          : <DataTable columns={columns} rows={data} isLoading={loading} onRowClick={(p) => navigate(`/problems/${p.id}`)} />}
      </Card>
    </>
  )
}
