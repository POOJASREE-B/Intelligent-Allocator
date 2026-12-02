import React from 'react'
export default function PageHeader({ title, subtitle, action, breadcrumb }) {
  return <div className="flex items-end justify-between gap-4 mb-7 flex-wrap"><div className="min-w-0">{breadcrumb && <div className="mb-1.5">{breadcrumb}</div>}<h1 className="font-display text-3xl text-ink">{title}</h1>{subtitle && <p className="text-ink-muted mt-1.5 text-sm max-w-prose">{subtitle}</p>}</div>{action && <div className="flex items-center gap-2">{action}</div>}</div>
}
