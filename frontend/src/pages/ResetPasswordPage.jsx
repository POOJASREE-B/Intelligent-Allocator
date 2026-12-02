import React, { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { KeyRound } from 'lucide-react'
import AuthShell from '../components/auth/AuthShell'
import { authApi } from '../api/auth'
import { extractErrorMessage } from '../api/client'
import { useToast } from '../context/ToastContext'
import { PASSWORD_MAX, PASSWORD_RULES, missingPasswordRules } from '../utils/validation'
import { Field, Input } from '../components/ui/FormControls'
import Button from '../components/ui/Button'

/** The link carries the token in the URL fragment (#token=...): browsers never send a fragment to a server or in a Referer header. */
function readToken() {
  const match = /(?:^#|&)token=([A-Za-z0-9_-]+)/.exec(window.location.hash)
  return match ? match[1] : ''
}

export default function ResetPasswordPage() {
  const navigate = useNavigate()
  const toast = useToast()
  const [token] = useState(readToken)
  const [password, setPassword] = useState('')
  const [confirm, setConfirm] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  // Take the token out of the address bar and history as soon as it has been read.
  useEffect(() => { if (window.location.hash) window.history.replaceState(null, '', window.location.pathname) }, [])

  const submit = async (e) => {
    e.preventDefault(); setError('')
    const missing = missingPasswordRules(password)
    if (missing.length) { setError(`Password needs ${missing.map((m) => m.label).join(', ')}.`); return }
    if (password !== confirm) { setError('Passwords do not match.'); return }
    setBusy(true)
    try {
      await authApi.resetPassword(token, password)
      toast.success('Password changed. Sign in with the new one.')
      navigate('/login', { replace: true })
    } catch (err) { setError(extractErrorMessage(err)) } finally { setBusy(false) }
  }

  if (!token) {
    return (
      <AuthShell>
        <h1 className="font-display text-3xl text-ink">This link is incomplete</h1>
        <p className="text-sm text-ink-muted mt-2">Open the link from the email again, or ask for a new one.</p>
        <p className="text-sm mt-6"><Link to="/forgot-password" className="text-accent font-semibold underline underline-offset-4">Ask for a new link</Link></p>
      </AuthShell>
    )
  }
  return (
    <AuthShell>
      <h1 className="font-display text-3xl text-ink">Choose a new password</h1>
      <p className="text-sm text-ink-muted mt-1.5 mb-7">You will be signed out everywhere else.</p>
      <form onSubmit={submit} className="flex flex-col gap-4" noValidate>
        {error && <div role="alert" className="bg-match-low/10 border border-match-low/30 text-match-low text-sm rounded-lg px-3 py-2">{error}</div>}
        <Field label="New password" required>
          <Input type="password" autoComplete="new-password" value={password} onChange={(e) => setPassword(e.target.value)} maxLength={PASSWORD_MAX} required />
          {password && <ul className="mt-2 flex flex-wrap gap-x-3 gap-y-1">{PASSWORD_RULES.map((r) => <li key={r.label} className={`text-xs ${r.test(password) ? 'text-match-high' : 'text-ink-faint'}`}>{r.test(password) ? '✓' : '○'} {r.label}</li>)}</ul>}
        </Field>
        <Field label="Confirm new password" required><Input type="password" autoComplete="new-password" value={confirm} onChange={(e) => setConfirm(e.target.value)} maxLength={PASSWORD_MAX} required /></Field>
        <Button type="submit" icon={KeyRound} loading={busy} size="lg" className="w-full">Change password</Button>
      </form>
    </AuthShell>
  )
}
