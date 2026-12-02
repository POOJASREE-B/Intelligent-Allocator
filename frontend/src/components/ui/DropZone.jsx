import React, { useRef, useState } from 'react'
import { UploadCloud } from 'lucide-react'

/**
 * A drop box for files: drag them in, click it, or focus it and press Enter. It only hands the chosen files to `onFiles`;
 * what happens to them (checks, upload, progress) is the page's business.
 */
export default function DropZone({ onFiles, disabled = false, title, hint, accept, multiple = true }) {
  const input = useRef(null)
  const [over, setOver] = useState(false)
  const depth = useRef(0)                                   // dragenter/leave also fire for child elements

  const take = (list) => { const files = Array.from(list || []); if (files.length && !disabled) onFiles(multiple ? files : files.slice(0, 1)) }
  const onDrop = (e) => { e.preventDefault(); depth.current = 0; setOver(false); take(e.dataTransfer?.files) }
  const onEnter = (e) => { e.preventDefault(); depth.current += 1; setOver(true) }
  const onLeave = () => { depth.current = Math.max(0, depth.current - 1); if (depth.current === 0) setOver(false) }

  return (
    <div
      onDragEnter={onEnter} onDragOver={(e) => e.preventDefault()} onDragLeave={onLeave} onDrop={onDrop}
      data-testid="dropzone" data-over={over}
      className={`relative rounded-xl border-2 border-dashed transition-all duration-200 ${over ? 'border-accent bg-accent/10 scale-[1.01]' : 'border-border-strong/50 hover:border-accent'} ${disabled ? 'opacity-60' : ''}`}
    >
      <label className={`flex flex-col items-center text-center gap-2 px-6 py-10 ${disabled ? 'cursor-not-allowed' : 'cursor-pointer'}`}>
        <UploadCloud size={36} strokeWidth={1.6} className={`transition-transform duration-200 ${over ? '-translate-y-1 text-accent' : 'text-ink-muted'}`} aria-hidden="true" />
        <span className="font-display text-xl font-semibold text-ink">{over ? 'Drop to upload' : title}</span>
        <span className="text-ink-muted">or <span className="text-accent font-semibold underline underline-offset-4">choose files</span> from your computer</span>
        {hint && <span className="text-sm text-ink-faint mt-1 max-w-[52ch]">{hint}</span>}
        <input ref={input} type="file" multiple={multiple} accept={accept} disabled={disabled} aria-label="Choose files to upload"
          className="sr-only" onChange={(e) => { take(e.target.files); e.target.value = '' }} />
      </label>
    </div>
  )
}
