import React, { useEffect, useState } from 'react'
import { Outlet, useLocation } from 'react-router-dom'
import Sidebar from './Sidebar'
import Topbar from './Topbar'
import { LABELS } from './Breadcrumbs'

export default function AppLayout() {
  const { pathname } = useLocation()
  // The browser tab names the page, so several open tabs can be told apart and the history makes sense.
  useEffect(() => {
    const last = pathname.split('/').filter(Boolean).pop()
    document.title = `${last ? (LABELS[last] || 'Details') : 'Dashboard'} · Intelligent Allocator`
  }, [pathname])
  const [mobileNavOpen, setMobileNavOpen] = useState(false)
  const [collapsed, setCollapsed] = useState(() => localStorage.getItem('ia_sidebar_collapsed') === '1')
  const toggleCollapse = () => setCollapsed((c) => { localStorage.setItem('ia_sidebar_collapsed', c ? '0' : '1'); return !c })
  return (
    <div className="flex h-screen overflow-hidden">
      <a href="#main" className="sr-only focus:not-sr-only focus:fixed focus:z-50 focus:left-3 focus:top-3 focus:bg-accent focus:text-accent-ink focus:px-4 focus:py-2 focus:rounded-lg">Skip to content</a>
      <Sidebar open={mobileNavOpen} collapsed={collapsed} onToggleCollapse={toggleCollapse} onNavigate={() => setMobileNavOpen(false)} />
      {mobileNavOpen && <div className="fixed inset-0 bg-ink/50 z-30 lg:hidden" onClick={() => setMobileNavOpen(false)} />}
      <div className="flex-1 flex flex-col min-w-0">
        <Topbar onMenuClick={() => setMobileNavOpen(true)} />
        <main id="main" tabIndex={-1} className="flex-1 overflow-y-auto scrollbar-thin outline-none">
          <div key={pathname} className="page-in max-w-[96rem] mx-auto px-4 lg:px-8 py-6 lg:py-8"><Outlet /></div>
        </main>
      </div>
    </div>
  )
}
