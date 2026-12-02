import React from 'react'
import { LoadingState, EmptyState } from './States'
export default function DataTable({ columns, rows, isLoading, emptyTitle = 'Nothing here yet', emptyDescription, onRowClick, keyField = 'id' }) {
  if (isLoading) return <LoadingState />
  if (!rows || rows.length === 0) return <EmptyState title={emptyTitle} description={emptyDescription} />
  return (
    <div className="overflow-x-auto -mx-5">
      <table className="w-full text-sm">
        <thead><tr className="border-b border-border">{columns.map((c) => <th key={c.key} className={`${c.sticky ? 'sticky right-0 bg-bg ' : ''}text-left font-medium text-ink-muted px-5 py-2.5 whitespace-nowrap text-xs uppercase tracking-wide`}>{c.header}</th>)}</tr></thead>
        <tbody>{rows.map((row) => <tr key={row[keyField]} onClick={onRowClick ? () => onRowClick(row) : undefined} className={`border-b border-border last:border-0 ${onRowClick ? 'cursor-pointer hover:bg-surface-alt/60' : ''} transition-colors`}>{columns.map((c) => <td key={c.key} className={`px-5 py-3 align-middle ${c.sticky ? 'sticky right-0 bg-bg ' : ''}${c.className || ''}`}>{c.render ? c.render(row) : row[c.key]}</td>)}</tr>)}</tbody>
      </table>
    </div>
  )
}
