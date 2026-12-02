import React from 'react'
const baseClass = 'w-full rounded-lg border border-border-strong/60 bg-surface px-3 py-2 text-sm text-ink placeholder:text-ink-faint focus:border-accent transition-colors disabled:bg-surface-alt disabled:text-ink-faint'
export function Field({ label, required, error, hint, children }) {
  return <label className="block">{label && <span className="block text-sm font-medium text-ink mb-1.5">{label}{required && <span className="text-match-low ml-0.5">*</span>}</span>}{children}{hint && !error && <span className="block text-xs text-ink-muted mt-1">{hint}</span>}{error && <span className="block text-xs text-match-low mt-1">{error}</span>}</label>
}
export function Input({ className = '', error, ...props }) { return <input className={`${baseClass} ${error ? 'border-match-low' : ''} ${className}`} {...props} /> }
export function Textarea({ className = '', error, rows = 3, ...props }) { return <textarea rows={rows} className={`${baseClass} ${error ? 'border-match-low' : ''} ${className}`} {...props} /> }
export function Select({ className = '', error, children, ...props }) { return <select className={`${baseClass} ${error ? 'border-match-low' : ''} ${className}`} {...props}>{children}</select> }
