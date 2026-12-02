import React, { useState } from 'react'
import { Link, Navigate, useNavigate } from 'react-router-dom'
import { UserPlus, Eye, EyeOff, UserRound, Building2 } from 'lucide-react'
import AuthShell from '../components/auth/AuthShell'
import { useAuth } from '../context/AuthContext'
import { useToast } from '../context/ToastContext'
import { extractErrorMessage } from '../api/client'
import { Field, Input } from '../components/ui/FormControls'
import Button from '../components/ui/Button'
import { EMAIL_MAX, PASSWORD_MAX, PASSWORD_RULES, missingPasswordRules, passwordTooLong, validateEmail } from '../utils/validation'

const ROLES = [
  { value: 'EMPLOYEE', label: 'I am an employee', hint: 'Build a profile and get matched to problems', icon: UserRound },
  { value: 'EMPLOYER', label: 'I am an employer', hint: 'Post problems and find the right people', icon: Building2 },
]

export default function RegisterPage() {
  const { user, register } = useAuth()
  const toast = useToast()
  const navigate = useNavigate()
  const [form, setForm] = useState({ role: 'EMPLOYEE', full_name: '', company: '', email: '', password: '', confirmPassword: '' })
  const [showPassword, setShowPassword] = useState(false)
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [error, setError] = useState('')
  const [conflict, setConflict] = useState(false)
  const [touched, setTouched] = useState({})
  if (user) return <Navigate to="/" replace />

  const update = (field) => (e) => setForm((f) => ({ ...f, [field]: e.target.value }))
  const blur = (field) => () => setTouched((t) => ({ ...t, [field]: true }))
  const emailError = validateEmail(form.email)

  const handleSubmit = async (e) => {
    e.preventDefault(); setError(''); setConflict(false)
    setTouched({ email: true })
    const missing = missingPasswordRules(form.password)
    if (!form.full_name.trim()) { setError('Please enter your name.'); return }
    if (form.role === 'EMPLOYER' && !form.company.trim()) { setError('Please enter your company name.'); return }
    if (emailError) { setError(emailError); return }
    if (missing.length) { setError(`Password needs ${missing.map((m) => m.label).join(', ')}.`); return }
    if (passwordTooLong(form.password)) { setError(`Password must be at most ${PASSWORD_MAX} characters.`); return }
    if (form.password !== form.confirmPassword) { setError('Passwords do not match.'); return }
    setIsSubmitting(true)
    try {
      await register({
        role: form.role, full_name: form.full_name.trim(), email: form.email.trim(), password: form.password,
        company: form.role === 'EMPLOYER' ? form.company.trim() : null,
      })
      toast.success('Account created - welcome!')
      navigate('/', { replace: true })
    } catch (err) {
      setError(extractErrorMessage(err))
      setConflict(err?.response?.status === 409)
    } finally { setIsSubmitting(false) }
  }

  return (
    <AuthShell>
        <h1 className="font-display text-3xl text-ink">Create your account</h1>
        <p className="text-sm text-ink-muted mt-1.5 mb-7">Employees keep a skills profile. Employers post problems and get ranked candidates.</p>
        <form onSubmit={handleSubmit} className="flex flex-col gap-4" noValidate>
          {error && (
            <div role="alert" className="bg-match-low/10 border border-match-low/20 text-match-low text-sm rounded-lg px-3 py-2">
              {error}{conflict && <> <Link to="/login" className="font-semibold underline">Sign in instead</Link>.</>}
            </div>
          )}
          <div className="grid grid-cols-2 gap-2" role="radiogroup" aria-label="Account type">
            {ROLES.map((role) => (
              <button type="button" key={role.value} role="radio" aria-checked={form.role === role.value} onClick={() => setForm((f) => ({ ...f, role: role.value }))}
                className={`text-left rounded-lg border p-3 transition-colors ${form.role === role.value ? 'border-accent border-2 bg-accent-light' : 'border-border-strong/60 hover:bg-surface-alt'}`}>
                <role.icon size={18} className={form.role === role.value ? 'text-accent' : 'text-ink-muted'} />
                <p className="text-sm font-medium text-ink mt-1.5">{role.label}</p>
                <p className="text-xs text-ink-muted mt-0.5">{role.hint}</p>
              </button>
            ))}
          </div>
          <Field label="Full name" required><Input value={form.full_name} onChange={update('full_name')} maxLength={120} autoComplete="name" required /></Field>
          {form.role === 'EMPLOYER' && <Field label="Company" required hint="Shown on the problems you post."><Input value={form.company} onChange={update('company')} maxLength={160} autoComplete="organization" required /></Field>}
          <Field label="Email" required error={touched.email ? emailError : ''}>
            <Input type="email" value={form.email} onChange={update('email')} onBlur={blur('email')} required maxLength={EMAIL_MAX} autoComplete="email" error={touched.email && !!emailError} />
          </Field>
          <Field label="Password" required>
            <div className="relative">
              <Input type={showPassword ? 'text' : 'password'} value={form.password} onChange={update('password')} required maxLength={PASSWORD_MAX} className="pr-10" autoComplete="new-password" />
              <button type="button" onClick={() => setShowPassword((v) => !v)} className="absolute right-3 top-1/2 -translate-y-1/2 text-ink-faint hover:text-ink-muted" aria-label="Toggle password visibility">{showPassword ? <EyeOff size={16} /> : <Eye size={16} />}</button>
            </div>
            {form.password && <ul className="mt-2 flex flex-wrap gap-x-3 gap-y-1">{PASSWORD_RULES.map((r) => <li key={r.label} className={`text-xs ${r.test(form.password) ? 'text-match-high' : 'text-ink-faint'}`}>{r.test(form.password) ? '✓' : '○'} {r.label}</li>)}</ul>}
          </Field>
          <Field label="Confirm password" required><Input type={showPassword ? 'text' : 'password'} value={form.confirmPassword} onChange={update('confirmPassword')} required maxLength={PASSWORD_MAX} autoComplete="new-password" /></Field>
          <Button type="submit" icon={UserPlus} loading={isSubmitting} className="w-full mt-1">Create account</Button>
        </form>
        <p className="text-sm text-ink-muted mt-6">Already have an account? <Link to="/login" className="text-accent font-semibold underline underline-offset-4 hover:text-accent-hover">Sign in</Link></p>
    </AuthShell>
  )
}
