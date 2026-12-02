import React from 'react'
import { NavLink, useNavigate } from 'react-router-dom'
import {
  LayoutDashboard, Users, FolderKanban, ClipboardList, UserCircle, Wrench, FileText, Inbox, LogOut,
  PanelLeftClose, PanelLeftOpen, Sun, Moon, FilePlus2, Scale, ShieldCheck, ScrollText, CalendarCheck, ListChecks,
} from 'lucide-react'
import { useAuth } from '../../context/AuthContext'
import { useTheme } from '../../context/ThemeContext'
import Avatar from '../ui/Avatar'
import Logo, { LogoMark } from './Logo'

const NAV = {
  EMPLOYEE: [
    { label: 'My work', items: [
      { to: '/', label: 'Dashboard', icon: LayoutDashboard, end: true },
      { to: '/today', label: 'Today', icon: CalendarCheck },
      { to: '/plans', label: 'Projects & plans', icon: ListChecks },
      { to: '/requests', label: 'Requests', icon: Inbox },
    ] },
    { label: 'My profile', items: [
      { to: '/profile', label: 'Profile & availability', icon: UserCircle },
      { to: '/skills', label: 'Skills', icon: Wrench },
      { to: '/documents', label: 'Documents', icon: FileText },
    ] },
  ],
  EMPLOYER: [
    { label: 'Hiring', items: [
      { to: '/', label: 'Dashboard', icon: LayoutDashboard, end: true },
      { to: '/problems/new', label: 'Post a problem', icon: FilePlus2 },
      { to: '/problems', label: 'Problems', icon: FolderKanban, end: true },
      { to: '/allocations', label: 'Allocations', icon: ClipboardList },
      { to: '/plans', label: 'Project tracking', icon: ListChecks },
    ] },
    { label: 'People', items: [{ to: '/talent', label: 'Talent directory', icon: Users }] },
    { label: 'Transparency', items: [{ to: '/ranking-model', label: 'How ranking works', icon: Scale }] },
  ],
  ADMIN: [
    { label: 'Administration', items: [
      { to: '/', label: 'Overview', icon: LayoutDashboard, end: true },
      { to: '/admin/users', label: 'Accounts', icon: Users },
      { to: '/admin/audit', label: 'Audit trail', icon: ScrollText },
    ] },
  ],
}
const ACCOUNT = { to: '/account', label: 'Account & security', icon: ShieldCheck }

export default function Sidebar({ open, collapsed, onToggleCollapse, onNavigate }) {
  const { user, logout } = useAuth()
  const { theme, toggleTheme } = useTheme()
  const navigate = useNavigate()
  const width = collapsed ? 'lg:w-[4.5rem]' : 'lg:w-64'
  const groups = NAV[user?.role] || []
  const handleLogout = () => { logout(); navigate('/login') }

  return (
    <aside className={`fixed lg:static inset-y-0 left-0 z-40 w-64 ${width} bg-surface border-r border-border flex flex-col transition-all duration-200 ${open ? 'translate-x-0' : '-translate-x-full lg:translate-x-0'}`}>
      <div className={`h-20 flex items-center shrink-0 ${collapsed ? 'lg:justify-center px-3' : 'px-5 justify-between'}`}>
        {collapsed ? <LogoMark /> : <Logo />}
        {!collapsed && <button onClick={onToggleCollapse} className="hidden lg:block text-ink-faint hover:text-ink" aria-label="Collapse sidebar"><PanelLeftClose size={18} /></button>}
      </div>
      {collapsed && <button onClick={onToggleCollapse} className="hidden lg:flex justify-center py-2 text-ink-faint hover:text-ink" aria-label="Expand sidebar"><PanelLeftOpen size={18} /></button>}
      {!collapsed && user && <p className="px-5 -mt-2 mb-3 text-xs text-ink-muted truncate">{user.role === 'EMPLOYER' ? (user.company || 'Employer') : user.role === 'ADMIN' ? 'Administrator' : 'Employee'}</p>}

      <nav className="flex-1 overflow-y-auto scrollbar-thin py-2 px-3">
        {groups.map((group) => (
          <div key={group.label} className="mb-5 last:mb-0">
            {!collapsed && <p className="px-3 mb-1 text-xs font-semibold text-ink-faint">{group.label}</p>}
            <div className="flex flex-col gap-0.5">
              {group.items.map((item) => (
                <NavLink key={item.to} to={item.to} end={item.end} onClick={onNavigate} title={collapsed ? item.label : undefined}
                  className={({ isActive }) => `relative flex items-center gap-2.5 rounded-lg text-sm transition-colors ${collapsed ? 'lg:justify-center px-3 py-2.5' : 'px-3 py-2'} ${isActive ? 'bg-surface-alt text-ink font-semibold before:absolute before:left-0 before:top-1.5 before:bottom-1.5 before:w-[3px] before:rounded-full before:bg-accent' : 'text-ink-muted font-medium hover:bg-surface-alt/70 hover:text-ink'}`}>
                  <item.icon size={17} strokeWidth={2} className="shrink-0" aria-hidden="true" />{!collapsed && item.label}
                </NavLink>
              ))}
            </div>
          </div>
        ))}
        <div className="mt-5 pt-3 border-t border-border flex flex-col gap-0.5">
          <NavLink to={ACCOUNT.to} onClick={onNavigate} title={collapsed ? ACCOUNT.label : undefined}
            className={({ isActive }) => `flex items-center gap-2.5 rounded-lg text-sm transition-colors ${collapsed ? 'lg:justify-center px-3 py-2.5' : 'px-3 py-2'} ${isActive ? 'bg-surface-alt text-ink font-semibold' : 'text-ink-muted font-medium hover:bg-surface-alt/70 hover:text-ink'}`}>
            <ACCOUNT.icon size={17} strokeWidth={2} className="shrink-0" aria-hidden="true" />{!collapsed && ACCOUNT.label}
          </NavLink>
        </div>
      </nav>

      {user && (
        <div className="p-3 border-t border-border shrink-0">
          <div className={`flex items-center gap-2.5 ${collapsed ? 'lg:flex-col' : ''}`}>
            <Avatar name={user.full_name} size="sm" />
            {!collapsed && <div className="min-w-0 flex-1"><p className="text-sm font-medium text-ink truncate">{user.full_name}</p><p className="text-xs text-ink-faint truncate">{user.email}</p></div>}
            <button onClick={toggleTheme} className="p-1.5 rounded-lg text-ink-muted hover:text-ink hover:bg-surface-alt" aria-label={theme === 'dark' ? 'Switch to light theme' : 'Switch to dark theme'}>{theme === 'dark' ? <Sun size={16} /> : <Moon size={16} />}</button>
            <button onClick={handleLogout} className="p-1.5 rounded-lg text-ink-muted hover:text-match-low hover:bg-match-low/10" aria-label="Sign out"><LogOut size={16} /></button>
          </div>
        </div>
      )}
    </aside>
  )
}
