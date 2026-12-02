import React from 'react'
import { initials } from '../../utils/format'
const SIZES = { sm: 'w-7 h-7 text-xs', md: 'w-9 h-9 text-sm', lg: 'w-14 h-14 text-lg' }
// Square-ish tag with initials, like a name plate on a locker.
export default function Avatar({ name, size = 'md' }) { return <div className={`${SIZES[size]} rounded-lg bg-surface-alt text-ink border border-border font-display font-semibold flex items-center justify-center shrink-0`}>{initials(name)}</div> }
