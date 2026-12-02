import React from 'react'
export function Card({ children, className = '', padded = true, ...props }) {
  // Not a box: sections are set apart by a rule and space, so pages read as one sheet instead of stacked panels.
  return <div className={`border-t border-border ${padded ? 'pt-5 pb-1' : ''} ${className}`} {...props}>{children}</div>
}
export function CardHeader({ title, subtitle, action }) {
  return <div className="flex items-start justify-between gap-4 mb-4"><div><h3 className="font-display font-semibold text-ink text-lg">{title}</h3>{subtitle && <p className="text-sm text-ink-muted mt-0.5">{subtitle}</p>}</div>{action}</div>
}
