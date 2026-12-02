import React from 'react'
import { Loader2, Inbox, AlertTriangle } from 'lucide-react'
export function LoadingState({ label = 'Loading…' }) { return <div className="flex flex-col items-center justify-center gap-3 py-16 text-ink-muted"><Loader2 size={28} className="animate-spin text-accent" /><p className="text-sm">{label}</p></div> }
export function EmptyState({ icon: Icon = Inbox, title, description, action }) {
  return <div className="flex flex-col items-center justify-center gap-2 py-16 text-center px-6"><div className="w-12 h-12 rounded-full bg-surface-alt flex items-center justify-center mb-2"><Icon size={22} className="text-ink-faint" /></div><h3 className="font-display font-semibold text-ink">{title}</h3>{description && <p className="text-sm text-ink-muted max-w-sm">{description}</p>}{action && <div className="mt-3">{action}</div>}</div>
}
export function ErrorState({ message = 'Something went wrong.', onRetry }) {
  return <div className="flex flex-col items-center justify-center gap-2 py-16 text-center px-6"><div className="w-12 h-12 rounded-full bg-match-low/10 flex items-center justify-center mb-2"><AlertTriangle size={22} className="text-match-low" /></div><h3 className="font-display font-semibold text-ink">Couldn't load this</h3><p className="text-sm text-ink-muted max-w-sm">{message}</p>{onRetry && <button onClick={onRetry} className="mt-3 text-sm font-medium text-accent hover:text-accent-hover">Try again</button>}</div>
}
