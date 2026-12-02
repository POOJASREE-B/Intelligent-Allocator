import React, { useCallback, useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { Bell } from 'lucide-react'
import { notificationsApi } from '../../api/notifications'
import { utcDateTime } from '../../utils/format'

const POLL_MS = 60000

/** The bell: unread count, a short list, one click to open what it is about. It asks again every minute while the tab is visible. */
export default function NotificationBell() {
  const navigate = useNavigate()
  const [data, setData] = useState({ unread: 0, items: [] })
  const [open, setOpen] = useState(false)
  const box = useRef(null)

  const load = useCallback(async () => {
    try { setData(await notificationsApi.list()) } catch { /* a missed refresh is not worth a message; the next one tries again */ }
  }, [])
  useEffect(() => {
    load()
    const timer = setInterval(() => { if (document.visibilityState === 'visible') load() }, POLL_MS)
    return () => clearInterval(timer)
  }, [load])
  useEffect(() => {
    if (!open) return undefined
    const away = (e) => { if (box.current && !box.current.contains(e.target)) setOpen(false) }
    const esc = (e) => { if (e.key === 'Escape') setOpen(false) }
    document.addEventListener('mousedown', away)
    document.addEventListener('keydown', esc)
    return () => { document.removeEventListener('mousedown', away); document.removeEventListener('keydown', esc) }
  }, [open])

  const toggle = () => { if (!open) load(); setOpen((v) => !v) }
  const openItem = async (n) => {
    setOpen(false)
    if (!n.read) { try { await notificationsApi.read(n.id) } catch { /* still navigate */ } load() }
    if (n.link) navigate(n.link)
  }
  const markAll = async () => { try { setData(await notificationsApi.readAll()) } catch { load() } }

  return (
    <div ref={box} className="relative ml-auto">
      <button type="button" onClick={toggle} aria-label={data.unread ? `Notifications, ${data.unread} unread` : 'Notifications'} aria-expanded={open}
        className="relative p-2 text-ink-muted hover:text-ink">
        <Bell size={20} />
        {data.unread > 0 && <span className="absolute top-0.5 right-0 min-w-[18px] h-[18px] px-1 rounded-full bg-accent text-accent-ink text-[11px] font-semibold flex items-center justify-center">{data.unread > 9 ? '9+' : data.unread}</span>}
      </button>
      {open && (
        <div role="region" aria-label="Notifications" className="absolute right-0 mt-2 w-[22rem] max-w-[calc(100vw-2rem)] bg-surface border border-border rounded-xl shadow-popover z-50">
          <div className="flex items-center justify-between px-4 py-3 border-b border-border">
            <h2 className="font-display font-semibold text-ink">Notifications</h2>
            {data.unread > 0 && <button type="button" onClick={markAll} className="text-sm font-medium text-accent hover:text-accent-hover">Mark all read</button>}
          </div>
          {data.items.length === 0 ? <p className="px-4 py-8 text-sm text-ink-muted text-center">Nothing yet. Requests and plan decisions show up here.</p> : (
            <ul className="max-h-[26rem] overflow-y-auto divide-y divide-border">
              {data.items.map((n) => (
                <li key={n.id}>
                  <button type="button" onClick={() => openItem(n)} className="w-full text-left px-4 py-3 hover:bg-surface-alt flex gap-3">
                    <span className={`mt-1.5 w-2 h-2 rounded-full shrink-0 ${n.read ? 'bg-transparent' : 'bg-accent'}`} aria-hidden="true" />
                    <span className="min-w-0">
                      <span className={`block text-sm ${n.read ? 'text-ink-muted' : 'text-ink font-medium'}`}>{n.title}</span>
                      {n.body && <span className="block text-sm text-ink-muted truncate">{n.body}</span>}
                      <span className="block text-xs text-ink-faint mt-0.5">{utcDateTime(n.created_at)}</span>
                    </span>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </div>
  )
}
