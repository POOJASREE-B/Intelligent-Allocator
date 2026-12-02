import React from 'react'
import { Loader2 } from 'lucide-react'
const VARIANTS = {
  primary: 'bg-accent text-accent-ink hover:bg-accent-hover font-semibold',
  secondary: 'bg-surface text-ink border border-border-strong hover:bg-surface-alt',
  ghost: 'text-ink-muted hover:text-ink hover:bg-surface-alt',
  danger: 'bg-transparent text-match-low border border-match-low/40 hover:bg-match-low/10',
}
const SIZES = { sm: 'text-xs px-3 py-1.5 gap-1.5', md: 'text-sm px-4 py-2 gap-2', lg: 'text-sm px-5 py-2.5 gap-2' }
export default function Button({ variant = 'primary', size = 'md', icon: Icon, loading = false, disabled = false, className = '', children, ...props }) {
  return (
    <button disabled={disabled || loading} className={`inline-flex items-center justify-center whitespace-nowrap rounded-full font-medium transition-colors disabled:opacity-50 disabled:cursor-not-allowed ${VARIANTS[variant]} ${SIZES[size]} ${className}`} {...props}>
      {loading ? <Loader2 size={16} className="animate-spin" /> : Icon && <Icon size={16} aria-hidden="true" />}{children}
    </button>
  )
}
