import React, { useState } from 'react'
import { Link } from 'react-router-dom'
import { Mail } from 'lucide-react'
import AuthShell from '../components/auth/AuthShell'
import { authApi } from '../api/auth'
import { extractErrorMessage } from '../api/client'
import { validateEmail } from '../utils/validation'
import { Field, Input } from '../components/ui/FormControls'
import Button from '../components/ui/Button'

export default function ForgotPasswordPage() {
  const [email, setEmail] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [sent, setSent] = useState(false)

  const submit = async (e) => {
    e.preventDefault(); setError('')
    const problem = validateEmail(email)
    if (problem) { setError(problem); return }
    setBusy(true)
    try { await authApi.forgotPassword(email.trim()); setSent(true) }
    catch (err) { setError(extractErrorMessage(err)) }
    finally { setBusy(false) }
  }

  return (
    <AuthShell>
      <h1 className="font-display text-3xl text-ink">Reset your password</h1>
      {sent ? (
        <div className="mt-4" role="status">
          <p className="text-sm text-ink">If that address belongs to an account, a reset link is on its way. It works once and expires soon.</p>
          <p className="text-sm text-ink-muted mt-3">Nothing arrived? Check spam, or ask again in a few minutes.</p>
        </div>
      ) : (
        <>
          <p className="text-sm text-ink-muted mt-1.5 mb-7">Enter the email you registered with and we will send a link.</p>
          <form onSubmit={submit} className="flex flex-col gap-4" noValidate>
            {error && <div role="alert" className="bg-match-low/10 border border-match-low/30 text-match-low text-sm rounded-lg px-3 py-2">{error}</div>}
            <Field label="Email" required><Input autoFocus type="email" autoComplete="email" value={email} onChange={(e) => setEmail(e.target.value)} placeholder="you@company.com" required /></Field>
            <Button type="submit" icon={Mail} loading={busy} size="lg" className="w-full">Send reset link</Button>
          </form>
        </>
      )}
      <p className="text-sm text-ink-muted mt-6"><Link to="/login" className="text-accent font-semibold underline underline-offset-4 hover:text-accent-hover">Back to sign in</Link></p>
    </AuthShell>
  )
}
