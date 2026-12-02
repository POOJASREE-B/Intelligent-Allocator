import React, { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { KeyRound, LogOut, Download, Trash2, Smartphone } from 'lucide-react'
import { authApi } from '../api/auth'
import { accountApi } from '../api/account'
import { extractErrorMessage } from '../api/client'
import { useAuth } from '../context/AuthContext'
import { useToast } from '../context/ToastContext'
import { PASSWORD_MAX, PASSWORD_RULES, missingPasswordRules } from '../utils/validation'
import PageHeader from '../components/ui/PageHeader'
import { Card, CardHeader } from '../components/ui/Card'
import { Field, Input } from '../components/ui/FormControls'
import Button from '../components/ui/Button'
import Modal from '../components/ui/Modal'

const Alert = ({ children }) => <div role="alert" className="bg-match-low/10 border border-match-low/30 text-match-low text-sm rounded-lg px-3 py-2">{children}</div>

function ChangePassword() {
  const { replaceTokens } = useAuth()
  const toast = useToast()
  const [form, setForm] = useState({ current: '', next: '', confirm: '' })
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const set = (key) => (e) => setForm((f) => ({ ...f, [key]: e.target.value }))

  const submit = async (e) => {
    e.preventDefault(); setError('')
    const missing = missingPasswordRules(form.next)
    if (missing.length) { setError(`New password needs ${missing.map((m) => m.label).join(', ')}.`); return }
    if (form.next !== form.confirm) { setError('The new passwords do not match.'); return }
    setBusy(true)
    try {
      replaceTokens(await authApi.changePassword(form.current, form.next))
      setForm({ current: '', next: '', confirm: '' })
      toast.success('Password changed. Every other device was signed out.')
    } catch (err) { setError(extractErrorMessage(err)) } finally { setBusy(false) }
  }
  return (
    <Card>
      <CardHeader title="Change password" subtitle="Every other device is signed out when you do this." />
      <form onSubmit={submit} className="flex flex-col gap-4 max-w-md" noValidate>
        {error && <Alert>{error}</Alert>}
        <Field label="Current password" required><Input type="password" autoComplete="current-password" value={form.current} onChange={set('current')} maxLength={PASSWORD_MAX} required /></Field>
        <Field label="New password" required>
          <Input type="password" autoComplete="new-password" value={form.next} onChange={set('next')} maxLength={PASSWORD_MAX} required />
          {form.next && <ul className="mt-2 flex flex-wrap gap-x-3 gap-y-1">{PASSWORD_RULES.map((r) => <li key={r.label} className={`text-xs ${r.test(form.next) ? 'text-match-high' : 'text-ink-faint'}`}>{r.test(form.next) ? '✓' : '○'} {r.label}</li>)}</ul>}
        </Field>
        <Field label="Confirm new password" required><Input type="password" autoComplete="new-password" value={form.confirm} onChange={set('confirm')} maxLength={PASSWORD_MAX} required /></Field>
        <div><Button type="submit" icon={KeyRound} loading={busy}>Change password</Button></div>
      </form>
    </Card>
  )
}

function TwoFactor() {
  const { replaceTokens } = useAuth()
  const toast = useToast()
  const [state, setState] = useState(null)
  const [setup, setSetup] = useState(null)
  const [codes, setCodes] = useState(null)
  const [code, setCode] = useState('')
  const [password, setPassword] = useState('')
  const [mode, setMode] = useState(null)               // 'disable' | 'renew'
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const load = () => accountApi.mfa().then(setState).catch((err) => setError(extractErrorMessage(err)))
  React.useEffect(() => { load() }, [])
  const run = async (fn) => { setError(''); setBusy(true); try { await fn() } catch (err) { setError(extractErrorMessage(err)) } finally { setBusy(false) } }

  const start = () => run(async () => { setSetup(await accountApi.mfaSetup()); setCode('') })
  const enable = (e) => { e.preventDefault(); run(async () => {
    const done = await accountApi.mfaEnable(code.trim())
    if (done.tokens) replaceTokens(done.tokens)
    setCodes(done.recovery_codes); setSetup(null); setCode(''); toast.success('Two-factor authentication is on. Other devices were signed out.'); load()
  }) }
  const disable = (e) => { e.preventDefault(); run(async () => {
    await accountApi.mfaDisable(password, code.trim()); setMode(null); setCode(''); setPassword(''); toast.success('Two-factor authentication is off'); load()
  }) }
  const renew = (e) => { e.preventDefault(); run(async () => {
    const done = await accountApi.mfaRecoveryCodes(code.trim()); setCodes(done.recovery_codes); setMode(null); setCode(''); load()
  }) }

  return (
    <Card>
      <CardHeader title="Two-factor authentication" subtitle="A second step at sign-in: a 6-digit code from an authenticator app (Google Authenticator, Microsoft Authenticator, Authy, 1Password …)." />
      {error && <Alert>{error}</Alert>}
      {!state ? null : codes ? (
        <div className="space-y-3 mt-3">
          <p className="text-sm text-ink">Save these recovery codes somewhere safe. Each works once if you lose your phone. They are shown only now.</p>
          <ul className="grid grid-cols-2 gap-x-6 gap-y-1 font-mono text-sm text-ink" aria-label="Recovery codes">{codes.map((c) => <li key={c}>{c}</li>)}</ul>
          <div className="flex gap-2">
            <Button variant="secondary" onClick={() => navigator.clipboard?.writeText(codes.join('\n')).then(() => toast.success('Copied'))}>Copy</Button>
            <Button onClick={() => setCodes(null)}>I have saved them</Button>
          </div>
        </div>
      ) : setup ? (
        <form onSubmit={enable} className="space-y-3 mt-3">
          <p className="text-sm text-ink">1. In your authenticator app choose “Add account”, then “Enter a setup key” and type this key (or open the link on your phone):</p>
          <p className="font-mono text-base text-ink break-all select-all" data-testid="mfa-secret">{setup.secret}</p>
          <a href={setup.otpauth_uri} className="text-sm text-accent underline underline-offset-4">Open in authenticator app</a>
          <Field label="2. Enter the 6-digit code the app shows" required><Input inputMode="numeric" autoComplete="one-time-code" value={code} onChange={(e) => setCode(e.target.value)} maxLength={10} autoFocus /></Field>
          <div className="flex gap-2"><Button type="submit" loading={busy} disabled={code.trim().length < 6}>Turn on</Button><Button type="button" variant="secondary" onClick={() => setSetup(null)}>Cancel</Button></div>
        </form>
      ) : state.enabled ? (
        <div className="mt-3 space-y-3">
          <p className="text-sm text-ink">On. {state.recovery_codes_left} recovery code{state.recovery_codes_left === 1 ? '' : 's'} left.</p>
          {mode ? (
            <form onSubmit={mode === 'disable' ? disable : renew} className="space-y-3">
              {mode === 'disable' && <Field label="Password" required><Input type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} /></Field>}
              <Field label="Current authentication code" required><Input inputMode="numeric" autoComplete="one-time-code" value={code} onChange={(e) => setCode(e.target.value)} maxLength={40} /></Field>
              <div className="flex gap-2"><Button type="submit" variant={mode === 'disable' ? 'danger' : 'primary'} loading={busy} disabled={!code.trim() || (mode === 'disable' && !password)}>{mode === 'disable' ? 'Turn off' : 'Make new codes'}</Button><Button type="button" variant="secondary" onClick={() => { setMode(null); setError('') }}>Cancel</Button></div>
            </form>
          ) : (
            <div className="flex gap-2 flex-wrap"><Button variant="secondary" onClick={() => setMode('renew')}>New recovery codes</Button><Button variant="danger" onClick={() => setMode('disable')}>Turn off</Button></div>
          )}
        </div>
      ) : (
        <div className="mt-3"><Button icon={Smartphone} loading={busy} onClick={start}>Set up</Button></div>
      )}
    </Card>
  )
}

function Sessions() {
  const { replaceTokens } = useAuth()
  const toast = useToast()
  const [busy, setBusy] = useState(false)
  const run = async () => {
    setBusy(true)
    try { replaceTokens(await authApi.logoutAll()); toast.success('Signed out everywhere else. This device stays signed in.') }
    catch (err) { toast.error(extractErrorMessage(err)) } finally { setBusy(false) }
  }
  return (
    <Card>
      <CardHeader title="Sign out everywhere" subtitle="Lost a laptop, or used a shared computer? This ends every other session straight away." />
      <Button variant="secondary" icon={LogOut} loading={busy} onClick={run}>Sign out other devices</Button>
    </Card>
  )
}

function YourData() {
  const toast = useToast()
  const [busy, setBusy] = useState(false)
  const run = async () => {
    setBusy(true)
    try { await accountApi.exportData() } catch (err) { toast.error(extractErrorMessage(err)) } finally { setBusy(false) }
  }
  return (
    <Card>
      <CardHeader title="Download your data" subtitle="Everything held about this account as one JSON file: profile, skills, documents (text and details), allocations and your own activity log. Uploaded files are downloaded from the Documents page." />
      <Button variant="secondary" icon={Download} loading={busy} onClick={run}>Download my data</Button>
    </Card>
  )
}

function DeleteAccount() {
  const { logout } = useAuth()
  const navigate = useNavigate()
  const toast = useToast()
  const [open, setOpen] = useState(false)
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const close = () => { setOpen(false); setPassword(''); setError('') }
  const confirm = async (e) => {
    e.preventDefault(); setError(''); setBusy(true)
    try {
      await accountApi.deleteAccount(password)
      logout()
      toast.success('Your account has been deleted.')
      navigate('/login', { replace: true })
    } catch (err) { setError(extractErrorMessage(err)) } finally { setBusy(false) }
  }
  return (
    <Card>
      <CardHeader title="Delete account" subtitle="Permanent. Your profile, skills, documents, postings and requests are erased and cannot be recovered. Not possible while you have an accepted assignment in progress." />
      <Button variant="danger" icon={Trash2} onClick={() => setOpen(true)}>Delete my account…</Button>
      <Modal open={open} onClose={close} title="Delete your account?" width="max-w-md">
        <form onSubmit={confirm} className="flex flex-col gap-4">
          <p className="text-sm text-ink-muted">This cannot be undone. Type your password to confirm.</p>
          {error && <Alert>{error}</Alert>}
          <Field label="Password" required><Input autoFocus type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} maxLength={PASSWORD_MAX} required /></Field>
          <div className="flex justify-end gap-2"><Button type="button" variant="secondary" onClick={close}>Cancel</Button><Button type="submit" variant="danger" loading={busy} disabled={!password}>Delete permanently</Button></div>
        </form>
      </Modal>
    </Card>
  )
}

export default function AccountPage() {
  const { user } = useAuth()
  return (
    <div className="max-w-3xl">
      <PageHeader title="Account & security" subtitle={`Signed in as ${user.email}.`} />
      <div className="flex flex-col gap-5">
        <ChangePassword />
        <TwoFactor />
        <Sessions />
        <YourData />
        <DeleteAccount />
      </div>
    </div>
  )
}
