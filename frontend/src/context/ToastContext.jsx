import React, { createContext, useCallback, useContext, useState } from 'react'
import { CheckCircle2, XCircle, Info, X } from 'lucide-react'
const ToastContext = createContext(null)
let idCounter = 0
export function ToastProvider({ children }) {
  const [toasts, setToasts] = useState([])
  const dismiss = useCallback((id) => setToasts((c) => c.filter((t) => t.id !== id)), [])
  const push = useCallback((message, variant = 'info') => {
    const id = ++idCounter
    setToasts((c) => [...c, { id, message, variant }])
    setTimeout(() => dismiss(id), 5000)
  }, [dismiss])
  const toast = { success: (m) => push(m, 'success'), error: (m) => push(m, 'error'), info: (m) => push(m, 'info') }
  return (
    <ToastContext.Provider value={toast}>
      {children}
      <div className="fixed bottom-6 right-6 z-[100] flex flex-col gap-2 w-80">
        {toasts.map((t) => (
          <div key={t.id} className="flex items-start gap-2.5 bg-surface text-ink border border-border-strong rounded-xl shadow-popover px-4 py-3 animate-toast-in">
            {t.variant === 'success' && <CheckCircle2 size={18} className="text-match-high shrink-0" />}
            {t.variant === 'error' && <XCircle size={18} className="text-match-low shrink-0" />}
            {t.variant === 'info' && <Info size={18} className="text-accent shrink-0" />}
            <p className="text-sm leading-snug flex-1">{t.message}</p>
            <button onClick={() => dismiss(t.id)} className="text-ink-faint hover:text-ink transition-colors" aria-label="Dismiss"><X size={16} /></button>
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  )
}
export function useToast() {
  const context = useContext(ToastContext)
  if (!context) throw new Error('useToast must be used within a ToastProvider')
  return context
}
