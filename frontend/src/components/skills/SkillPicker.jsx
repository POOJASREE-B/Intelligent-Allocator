import React, { useEffect, useRef, useState } from 'react'
import { Search, BadgeCheck } from 'lucide-react'
import { catalogApi } from '../../api/catalog'
import { useDebounced } from '../../hooks'
import { Input } from '../ui/FormControls'

/**
 * Type-ahead over the ESCO / O*NET catalogue. value = {skill_id, label}.
 * Typing something that is not in the catalogue is allowed (skill_id stays null) - the backend links it when the name matches exactly.
 */
export default function SkillPicker({ value, onChange, placeholder = 'Search skills, e.g. Python, SQL, project management', autoFocus, 'aria-label': ariaLabel = 'Skill' }) {
  const [text, setText] = useState(value?.label || '')
  const [hits, setHits] = useState([])
  const [open, setOpen] = useState(false)
  const [searching, setSearching] = useState(false)
  const debounced = useDebounced(text, 250)
  const skipNext = useRef(false)

  useEffect(() => { if (!value?.label) setText('') }, [value?.label])
  useEffect(() => {
    if (skipNext.current) { skipNext.current = false; return }
    const query = debounced.trim()
    if (query.length < 2) { setHits([]); return }
    if (value?.skill_id && value.label === query) return        // already a chosen catalogue skill (e.g. prefilled): no search, no dropdown
    let cancelled = false
    setSearching(true)
    catalogApi.search(query).then((rows) => { if (!cancelled) { setHits(rows); setOpen(true) } })
      .catch(() => { if (!cancelled) setHits([]) })
      .finally(() => { if (!cancelled) setSearching(false) })
    return () => { cancelled = true }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [debounced])

  const pick = (hit) => { skipNext.current = true; setText(hit.label); setOpen(false); setHits([]); onChange({ skill_id: hit.id, label: hit.label }) }

  return (
    <div className="relative">
      <div className="relative">
        <Search size={15} className="absolute left-3 top-1/2 -translate-y-1/2 text-ink-faint" />
        <Input aria-label={ariaLabel} autoFocus={autoFocus} className="pl-9" value={text} placeholder={placeholder} autoComplete="off"
          onChange={(e) => { setText(e.target.value); onChange({ skill_id: null, label: e.target.value }) }}
          onFocus={() => hits.length && setOpen(true)} onBlur={() => setTimeout(() => setOpen(false), 150)} />
      </div>
      {value?.skill_id && <p className="text-xs text-match-high mt-1 flex items-center gap-1"><BadgeCheck size={12} /> Catalogue skill</p>}
      {!value?.skill_id && text.trim().length >= 2 && !searching && <p className="text-xs text-ink-faint mt-1">Not picked from the catalogue - it will be saved as typed and linked if the name matches exactly.</p>}
      {open && hits.length > 0 && (
        <ul role="listbox" className="absolute z-20 left-0 right-0 mt-1 max-h-64 overflow-y-auto scrollbar-thin bg-surface border border-border rounded-lg shadow-popover">
          {hits.map((hit) => (
            <li key={hit.id} role="option" aria-selected={value?.skill_id === hit.id}>
              <button type="button" onMouseDown={(e) => e.preventDefault()} onClick={() => pick(hit)} className="w-full text-left px-3 py-2 hover:bg-surface-alt transition-colors">
                <span className="text-sm text-ink">{hit.label}</span>
                <span className="ml-2 text-xs text-ink-faint">{hit.kind}{hit.matched_alias ? ` · also "${hit.matched_alias}"` : ''}</span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
