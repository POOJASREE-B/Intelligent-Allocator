import React, { useEffect, useState } from 'react'
import { plansApi } from '../../api/plans'
import { Card, CardHeader } from '../ui/Card'
import Badge from '../ui/Badge'
import { PLAN_STATUS } from '../../utils/enums'
import { utcDateTime } from '../../utils/format'

const EVENT = {
  auto_generated: 'Plan drafted automatically', submitted: 'Sent for approval', approved: 'Approved', changes_requested: 'Changes requested',
  employer_edit: 'Changed by the employer', employee_edit: 'Changed by the employee', extra_work: 'Extra work logged', all_tasks_done: 'Every task checked off',
  completed: 'Project completed', cancelled: 'Allocation cancelled', history_started: 'History starts here',
}

/** The plan's trail, oldest first: what happened, who did it, when, and the status it moved from and to. Read-only. */
export default function PlanHistory({ allocationId, refreshKey }) {
  const [events, setEvents] = useState(null)
  useEffect(() => {
    let alive = true
    plansApi.history(allocationId).then((rows) => { if (alive) setEvents(rows) }).catch(() => { if (alive) setEvents([]) })
    return () => { alive = false }
  }, [allocationId, refreshKey])
  if (!events || events.length === 0) return null
  return (
    <Card>
      <CardHeader title="History" subtitle="Every change to this plan, as it happened." />
      <ol className="space-y-3 mb-4">
        {events.map((e) => (
          <li key={e.id} className="text-sm">
            <p className="text-ink"><span className="font-medium">{EVENT[e.event] || e.event}</span>
              <span className="text-ink-muted"> · {e.actor_name || (e.actor_role === 'SYSTEM' ? 'System' : e.actor_role.toLowerCase())} · {utcDateTime(e.at)}</span>
              {e.from_status && e.from_status !== e.to_status && (
                <span className="ml-2 inline-flex gap-1 items-center"><Badge tone={(PLAN_STATUS[e.from_status] || PLAN_STATUS.DRAFT).tone}>{(PLAN_STATUS[e.from_status] || PLAN_STATUS.DRAFT).label}</Badge>
                  <span aria-hidden="true">→</span><Badge tone={(PLAN_STATUS[e.to_status] || PLAN_STATUS.DRAFT).tone}>{(PLAN_STATUS[e.to_status] || PLAN_STATUS.DRAFT).label}</Badge></span>
              )}
            </p>
            {e.note && <p className="text-ink-muted">{e.note}</p>}
          </li>
        ))}
      </ol>
    </Card>
  )
}
