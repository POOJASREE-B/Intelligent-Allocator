import React from 'react'
import { Link, useLocation } from 'react-router-dom'
import { ChevronRight, Home } from 'lucide-react'

export const LABELS = {
  requests: 'Requests', profile: 'Profile & availability', skills: 'Skills', documents: 'Documents',
  problems: 'Problems', allocations: 'Allocations', talent: 'Talent directory', new: 'New', 'ranking-model': 'How ranking works',
  account: 'Account & security', today: 'Today', plans: 'Projects', admin: 'Administration', users: 'Accounts', audit: 'Audit trail',
}

export default function Breadcrumbs() {
  const { pathname } = useLocation()
  const parts = pathname.split('/').filter(Boolean)
  if (parts.length === 0) return <span className="text-sm font-medium text-ink">Dashboard</span>
  let acc = ''
  return (
    <nav aria-label="Breadcrumb" className="flex items-center gap-1.5 text-sm">
      <Link to="/" className="text-ink-faint hover:text-ink" aria-label="Dashboard"><Home size={15} /></Link>
      {parts.map((part, index) => {
        acc += `/${part}`
        const label = LABELS[part] || `#${part}`
        const last = index === parts.length - 1
        return (
          <React.Fragment key={acc}>
            <ChevronRight size={14} className="text-ink-faint" />
            {last ? <span className="font-medium text-ink">{label}</span> : <Link to={acc} className="text-ink-muted hover:text-ink">{label}</Link>}
          </React.Fragment>
        )
      })}
    </nav>
  )
}
