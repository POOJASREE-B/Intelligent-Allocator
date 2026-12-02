import React from 'react'
import { ChevronLeft, ChevronRight } from 'lucide-react'

/** page is 1-based, as in the API: {page, size, total}. */
export default function Pagination({ page, size, total, onPageChange }) {
  const pages = Math.max(1, Math.ceil((total || 0) / (size || 1)))
  if (pages <= 1) return null
  return (
    <div className="flex items-center justify-between border-t border-border pt-4 mt-4">
      <p className="text-sm text-ink-muted">Page <span className="font-medium text-ink">{page}</span> of <span className="font-medium text-ink">{pages}</span><span className="text-ink-faint"> · {total} total</span></p>
      <div className="flex gap-1.5">
        <button onClick={() => onPageChange(page - 1)} disabled={page <= 1} className="p-1.5 rounded-lg border border-border text-ink-muted hover:bg-surface-alt disabled:opacity-40 disabled:cursor-not-allowed transition-colors" aria-label="Previous page"><ChevronLeft size={16} /></button>
        <button onClick={() => onPageChange(page + 1)} disabled={page >= pages} className="p-1.5 rounded-lg border border-border text-ink-muted hover:bg-surface-alt disabled:opacity-40 disabled:cursor-not-allowed transition-colors" aria-label="Next page"><ChevronRight size={16} /></button>
      </div>
    </div>
  )
}
