import { useCallback, useEffect, useState } from 'react'
import { extractErrorMessage } from './api/client'

/** Load data once (and on demand): { data, error, loading, reload, setData }. */
export function useLoader(loader, deps = []) {
  const [state, setState] = useState({ data: null, error: '', loading: true })
  const run = useCallback(async () => {
    setState((s) => ({ ...s, loading: true, error: '' }))
    try { setState({ data: await loader(), error: '', loading: false }) }
    catch (err) { setState({ data: null, error: extractErrorMessage(err), loading: false }) }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps)
  useEffect(() => { run() }, [run])
  return { ...state, reload: run, setData: (data) => setState((s) => ({ ...s, data })) }
}

export function useDebounced(value, delay = 300) {
  const [debounced, setDebounced] = useState(value)
  useEffect(() => { const timer = setTimeout(() => setDebounced(value), delay); return () => clearTimeout(timer) }, [value, delay])
  return debounced
}

/** Asks the browser to confirm before the tab is closed or reloaded while there are unsaved edits. (Moving inside the app is not blocked.) */
export function useUnsavedWarning(dirty) {
  useEffect(() => {
    if (!dirty) return undefined
    const handler = (e) => { e.preventDefault(); e.returnValue = '' }
    window.addEventListener('beforeunload', handler)
    return () => window.removeEventListener('beforeunload', handler)
  }, [dirty])
}
