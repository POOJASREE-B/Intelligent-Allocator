import React from 'react'
import { TONE_CLASSES } from '../../utils/enums'
export default function Badge({ tone = 'neutral', children, className = '' }) {
  return <span className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-slot text-xs font-medium border whitespace-nowrap ${TONE_CLASSES[tone] || TONE_CLASSES.neutral} ${className}`}>{children}</span>
}
export function StatusBadge({ meta }) { if (!meta) return <Badge>Unknown</Badge>; return <Badge tone={meta.tone}>{meta.label}</Badge> }
