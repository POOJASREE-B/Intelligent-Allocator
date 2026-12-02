import React, { useCallback, useEffect, useRef, useState } from 'react'
import { Download, Trash2, Eye, EyeOff, FileText, CheckCircle2, AlertCircle, RotateCw, X, ChevronDown } from 'lucide-react'
import { meApi } from '../../api/me'
import { downloadFile, extractErrorMessage } from '../../api/client'
import { useLoader } from '../../hooks'
import { useToast } from '../../context/ToastContext'
import PageHeader from '../../components/ui/PageHeader'
import { Card } from '../../components/ui/Card'
import Badge from '../../components/ui/Badge'
import DropZone from '../../components/ui/DropZone'
import ConfirmModal from '../../components/ui/ConfirmModal'
import { EmptyState, LoadingState, ErrorState } from '../../components/ui/States'
import { DOCUMENT_KIND, EXTRACTION } from '../../utils/enums'
import { formatDate } from '../../utils/format'

const MAX_BYTES = 15 * 1024 * 1024
const formatSize = (bytes) => (bytes >= 1048576 ? `${(bytes / 1048576).toFixed(1)} MB` : `${Math.max(1, Math.round(bytes / 1024))} KB`)
let nextId = 1

function UploadRow({ item, onRetry, onDismiss }) {
  const { file, status, progress, message } = item
  return (
    <li className="row-in py-3 flex items-center gap-3" data-status={status}>
      {status === 'done' ? <CheckCircle2 size={20} className="text-match-high shrink-0" aria-hidden="true" />
        : status === 'error' ? <AlertCircle size={20} className="text-match-low shrink-0" aria-hidden="true" />
        : <FileText size={20} className="text-ink-faint shrink-0" aria-hidden="true" />}
      <div className="min-w-0 flex-1">
        <p className="truncate text-ink font-medium">{file.name} <span className="text-ink-faint font-normal text-sm">{formatSize(file.size)}</span></p>
        {status === 'uploading' && (
          <div className="mt-1.5 h-1.5 rounded-full bg-surface-alt overflow-hidden" role="progressbar" aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.round(progress * 100)} aria-label={`Uploading ${file.name}`}>
            <div className="h-full bg-accent transition-[width] duration-200 ease-out" style={{ width: `${Math.max(4, progress * 100)}%` }} />
          </div>
        )}
        <p className={`text-sm mt-0.5 ${status === 'error' ? 'text-match-low' : 'text-ink-muted'}`} role={status === 'error' ? 'alert' : undefined}>
          {status === 'waiting' && 'Waiting'}
          {status === 'uploading' && (progress >= 1 ? 'Reading the document…' : `Uploading ${Math.round(progress * 100)}%`)}
          {(status === 'done' || status === 'error') && message}
        </p>
      </div>
      {status === 'error' && item.retryable && <button type="button" onClick={() => onRetry(item.id)} className="p-2 rounded-lg text-ink-muted hover:text-ink hover:bg-surface-alt" aria-label={`Try ${file.name} again`}><RotateCw size={17} /></button>}
      {(status === 'done' || status === 'error') && <button type="button" onClick={() => onDismiss(item.id)} className="p-2 rounded-lg text-ink-muted hover:text-ink hover:bg-surface-alt" aria-label={`Dismiss ${file.name}`}><X size={17} /></button>}
    </li>
  )
}

export default function DocumentsPage() {
  const toast = useToast()
  const docs = useLoader(meApi.documents)
  const skills = useLoader(meApi.skills)
  const [queue, setQueue] = useState([])
  const [shared, setShared] = useState(true)
  const [toDelete, setToDelete] = useState(null)
  const [busy, setBusy] = useState(false)
  const running = useRef(false)
  const options = useRef({})
  options.current = { shared }
  const queueRef = useRef([])                               // the loop below reads the latest queue without waiting for a render
  const update = useCallback((fn) => { queueRef.current = fn(queueRef.current); setQueue(queueRef.current) }, [])
  const patch = useCallback((id, change) => update((q) => q.map((it) => (it.id === id ? { ...it, ...change } : it))), [update])

  // Files are sent one at a time, in order: the server reads each one (OCR can take a while) and a slow connection is not shared out.
  const pump = useCallback(async () => {
    if (running.current) return
    running.current = true
    try {
      let next
      while ((next = queueRef.current.find((it) => it.status === 'waiting'))) {
        patch(next.id, { status: 'uploading', progress: 0 })
        try {
          const saved = await meApi.uploadDocument({
            file: next.file, sharedWithEmployers: next.shared,
            onProgress: (p) => patch(next.id, { progress: p }),
          })
          const found = saved.suggestions || []
          const added = saved.auto_added?.length || 0
          patch(next.id, {
            status: 'done', progress: 1,
            message: `${DOCUMENT_KIND[saved.kind] || 'Document'}: ${found.length} skill${found.length === 1 ? '' : 's'} found (${found.slice(0, 8).map((x) => x.label).join(', ')}${found.length > 8 ? ', …' : ''}). ${added ? `${added} added to your profile at Intermediate.` : 'All were already on your profile.'}`,
          })
          docs.reload(); skills.reload()
        } catch (err) {
          patch(next.id, { status: 'error', retryable: !err.response || err.response.status >= 500 || err.response.status === 429, message: extractErrorMessage(err) })
        }
      }
    } finally { running.current = false }
  }, [docs, skills, patch])

  const add = useCallback((files) => {
    const accepted = []
    const rejected = []
    for (const file of files) {
      if (file.size === 0) rejected.push(`${file.name} is empty`)
      else if (file.size > MAX_BYTES) rejected.push(`${file.name} is over 15 MB`)
      else accepted.push({ id: nextId++, file, status: 'waiting', progress: 0, shared: options.current.shared })
    }
    if (rejected.length) toast.error(`Not uploaded: ${rejected.join('; ')}.`)
    if (!accepted.length) return
    update((q) => [...q, ...accepted])
    pump()
  }, [pump, toast, update])

  // Pasting a screenshot or a copied file anywhere on the page uploads it too.
  useEffect(() => {
    const onPaste = (e) => {
      if (/input|textarea|select/i.test(e.target?.tagName || '')) return
      const files = Array.from(e.clipboardData?.files || [])
      if (files.length) { e.preventDefault(); add(files) }
    }
    window.addEventListener('paste', onPaste)
    return () => window.removeEventListener('paste', onPaste)
  }, [add])

  const retry = (id) => { patch(id, { status: 'waiting', progress: 0, message: '' }); pump() }
  const dismiss = (id) => update((q) => q.filter((it) => it.id !== id))

  const toggleShare = async (doc) => {
    try { await meApi.updateDocument(doc.id, { shared_with_employers: !doc.shared_with_employers }); docs.reload() }
    catch (err) { toast.error(extractErrorMessage(err)) }
  }
  const download = (doc) => downloadFile(`/api/me/documents/${doc.id}/download`, doc.original_filename).catch((err) => toast.error(extractErrorMessage(err)))
  const remove = async () => {
    setBusy(true)
    try { await meApi.deleteDocument(toDelete.id); toast.success('Document deleted'); setToDelete(null); docs.reload(); skills.reload() }
    catch (err) { toast.error(extractErrorMessage(err)) } finally { setBusy(false) }
  }
  const rows = docs.data || []
  const active = queue.some((it) => it.status === 'waiting' || it.status === 'uploading')

  return (
    <>
      <PageHeader title="Documents" subtitle="Upload a resume, a certificate or a research paper. We read it (scans with OCR), show the skills found in it and add them to your profile at Intermediate; you set the real level afterwards. Any other kind of document, or one with no skills in it, is refused." />

      <DropZone onFiles={add} title="Drop your resume here"
        hint="Resume / CV, certificate or research paper only. PDF, Word, text, photo or scan, up to 15 MB each." />

      <details className="group mt-3">
        <summary className="inline-flex items-center gap-1.5 cursor-pointer text-sm text-ink-muted hover:text-ink select-none list-none">
          <ChevronDown size={16} className="transition-transform duration-200 group-open:rotate-180" aria-hidden="true" />Sharing
        </summary>
        <div className="grid md:grid-cols-2 gap-4 mt-3 max-w-3xl">
          <label className="md:col-span-2 flex items-center gap-2.5 cursor-pointer text-ink">
            <input type="checkbox" className="h-4 w-4 accent-[rgb(var(--color-accent))]" checked={shared} onChange={(e) => setShared(e.target.checked)} />
            Let employers download these files from my profile
          </label>
        </div>
      </details>

      {queue.length > 0 && (
        <ul className="divide-y divide-border mt-4" aria-label="Uploads" aria-live="polite">
          {queue.map((item) => <UploadRow key={item.id} item={item} onRetry={retry} onDismiss={dismiss} />)}
        </ul>
      )}

      <Card className="mt-8" aria-busy={active}>
        <h2 className="font-display text-xl font-semibold text-ink mb-3">Your documents</h2>
        {docs.loading ? <LoadingState /> : docs.error ? <ErrorState message={docs.error} onRetry={docs.reload} /> : rows.length === 0 ? (
          <EmptyState icon={FileText} title="No documents yet" description="Drop a resume, certificate or research paper above and we will list and add the skills we find in it." />
        ) : (
          <ul className="divide-y divide-border">
            {rows.map((doc) => (
              <li key={doc.id} className="py-3.5 flex items-start justify-between gap-4">
                <div className="min-w-0">
                  <p className="font-medium text-ink truncate">{doc.title}</p>
                  <p className="text-sm text-ink-faint mt-0.5">{DOCUMENT_KIND[doc.kind]} · {doc.original_filename} · {formatSize(doc.size_bytes)} · {formatDate(doc.uploaded_at)}</p>
                  <div className="flex items-center gap-2 mt-1.5 flex-wrap">
                    <Badge tone={EXTRACTION[doc.extraction_status].tone}>{EXTRACTION[doc.extraction_status].label}</Badge>
                    <Badge tone={doc.shared_with_employers ? 'accent' : 'neutral'}>{doc.shared_with_employers ? 'Shared with employers' : 'Private'}</Badge>
                    {doc.employee_skill_id && <Badge tone="high">Proof for a skill</Badge>}
                  </div>
                  {(doc.suggestions || []).length > 0 ? (
                    <div className="mt-2">
                      <p className="text-sm text-ink-muted mb-1">Skills found in this document ({doc.suggestions.length})</p>
                      <ul className="flex flex-wrap gap-1.5" aria-label={`Skills found in ${doc.title}`}>
                        {doc.suggestions.map((sk) => (
                          <li key={sk.skill_id}><Badge tone={sk.already_added ? 'high' : 'accent'}>{sk.label}{sk.occurrences > 1 ? ` ×${sk.occurrences}` : ''}</Badge></li>
                        ))}
                      </ul>
                    </div>
                  ) : <p className="text-sm text-ink-faint mt-2">No skills are recorded for this document.</p>}
                  {doc.extraction_detail && (doc.extraction_status !== 'OK' || /OCR/.test(doc.extraction_detail)) && <p className="text-sm text-ink-faint mt-1">{doc.extraction_detail}</p>}
                </div>
                <div className="flex gap-1 shrink-0">
                  <button className="p-2.5 rounded-lg text-ink-muted hover:text-ink hover:bg-surface-alt" aria-label={doc.shared_with_employers ? `Make ${doc.title} private` : `Share ${doc.title}`} onClick={() => toggleShare(doc)}>{doc.shared_with_employers ? <Eye size={18} /> : <EyeOff size={18} />}</button>
                  <button className="p-2.5 rounded-lg text-ink-muted hover:text-ink hover:bg-surface-alt" aria-label={`Download ${doc.title}`} onClick={() => download(doc)}><Download size={18} /></button>
                  <button className="p-2.5 rounded-lg text-ink-muted hover:text-match-low hover:bg-match-low/10" aria-label={`Delete ${doc.title}`} onClick={() => setToDelete(doc)}><Trash2 size={18} /></button>
                </div>
              </li>
            ))}
          </ul>
        )}
      </Card>
      <ConfirmModal open={!!toDelete} title="Delete this document?" message={`${toDelete?.title} will be permanently deleted.`} confirmLabel="Delete" danger loading={busy} onConfirm={remove} onClose={() => setToDelete(null)} />
    </>
  )
}
