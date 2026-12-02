import React from 'react'
import { Menu } from 'lucide-react'
import Breadcrumbs from './Breadcrumbs'
import NotificationBell from './NotificationBell'

export default function Topbar({ onMenuClick }) {
  return (
    <header className="h-14 border-b border-border bg-bg/85 backdrop-blur flex items-center gap-3 px-4 lg:px-8 shrink-0 sticky top-0 z-30">
      <button onClick={onMenuClick} className="lg:hidden text-ink-muted hover:text-ink" aria-label="Open menu"><Menu size={22} /></button>
      <Breadcrumbs />
      <NotificationBell />
    </header>
  )
}
