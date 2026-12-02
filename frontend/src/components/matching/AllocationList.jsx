import React, { useState } from 'react'
import { Link } from 'react-router-dom'
import { employerApi } from '../../api/employer'
import { extractErrorMessage } from '../../api/client'
import { useToast } from '../../context/ToastContext'
import Badge from '../ui/Badge'
import Button from '../ui/Button'
import { EmptyState, LoadingState, ErrorState } from '../ui/States'
import { ALLOCATION_STATUS } from '../../utils/enums'
import { formatDate, formatScore } from '../../utils/format'

/** loader = a useLoader() result for a list of allocations. */
export default function AllocationList({ loader, onChanged, hideProblem = false }) {
  const toast = useToast()
  const [busyId, setBusyId] = useState(null)
  const act = async (item, action, message) => {
    setBusyId(item.id)
    try { await employerApi[action](item.id); toast.success(message); onChanged() }
    catch (err) { toast.error(extractErrorMessage(err)); onChanged() } finally { setBusyId(null) }
  }
  if (loader.loading) return <LoadingState />
  if (loader.error) return <ErrorState message={loader.error} onRetry={loader.reload} />
  if (loader.data.length === 0) return <EmptyState title="No requests yet" description="Ask someone from the ranked list to join." />
  return (
    <ul className="divide-y divide-border -my-2">
      {loader.data.map((item) => {
        const meta = ALLOCATION_STATUS[item.status]
        return (
          <li key={item.id} className="py-3 flex items-center justify-between gap-4 flex-wrap">
            <div className="min-w-0">
              <p className="font-medium text-ink">{item.employee_name}{!hideProblem && <span className="text-ink-muted font-normal"> · {item.problem_title}</span>}</p>
              <p className="text-xs text-ink-faint">{item.hours_per_week} h/week · from {formatDate(item.start_date)}{item.end_date ? ` to ${formatDate(item.end_date)}` : ''}{item.match_score != null ? ` · fit ${formatScore(item.match_score)}` : ''}</p>
            </div>
            <div className="flex items-center gap-2">
              <Badge tone={meta.tone}>{meta.label}</Badge>
              {(item.status === 'ACCEPTED' || item.status === 'COMPLETED') && <Link to={`/plans/${item.id}`} className="text-sm font-semibold text-accent hover:text-accent-hover">Plan</Link>}
              {(item.status === 'PROPOSED' || item.status === 'ACCEPTED') && <Button size="sm" variant="secondary" loading={busyId === item.id} onClick={() => act(item, 'cancel', 'Request cancelled')}>Cancel</Button>}
              {item.status === 'ACCEPTED' && <Button size="sm" loading={busyId === item.id} onClick={() => act(item, 'complete', 'Marked as completed')}>Complete</Button>}
            </div>
          </li>
        )
      })}
    </ul>
  )
}
