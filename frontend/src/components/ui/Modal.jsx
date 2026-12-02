import React, { useEffect } from 'react'
import { X } from 'lucide-react'
export default function Modal({ open, onClose, title, children, width = 'max-w-lg' }) {
  useEffect(() => {
    if (!open) return
    const handleEscape = (e) => e.key === 'Escape' && onClose()
    document.addEventListener('keydown', handleEscape)
    document.body.style.overflow = 'hidden'
    return () => { document.removeEventListener('keydown', handleEscape); document.body.style.overflow = '' }
  }, [open, onClose])
  if (!open) return null
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-4">
      <div className="absolute inset-0 bg-black/60 backdrop-blur-[2px]" onClick={onClose} />
      <div role="dialog" aria-modal="true" aria-label={title} className={`relative bg-surface border border-border rounded-xl shadow-popover w-full ${width} max-h-[85vh] flex flex-col`}>
        <div className="flex items-center justify-between px-5 py-4 border-b border-border shrink-0"><h2 className="font-display font-semibold text-ink">{title}</h2><button onClick={onClose} className="text-ink-muted hover:text-ink transition-colors" aria-label="Close"><X size={18} /></button></div>
        <div className="px-5 py-4 overflow-y-auto scrollbar-thin">{children}</div>
      </div>
    </div>
  )
}
