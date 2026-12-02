import React, { useState } from 'react'
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom'
import { LogIn, Eye, EyeOff } from 'lucide-react'
import AuthShell from '../components/auth/AuthShell'
import { useAuth } from '../context/AuthContext'
import { useToast } from '../context/ToastContext'
import { extractErrorMessage } from '../api/client'
import { Field, Input } from '../components/ui/FormControls'
import Button from '../components/ui/Button'

export default function LoginPage() {
  const { user, login } = useAuth()
  const toast = useToast()
  const navigate = useNavigate()
  const location = useLocation()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [showPassword, setShowPassword] = useState(false)
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [error, setError] = useState('')
  const [otp, setOtp] = useState('')
  const [needsCode, setNeedsCode] = useState(false)

  if (user) return <Navigate to="/" replace />

  const handleSubmit = async (e) => {
    e.preventDefault(); setError(''); setIsSubmitting(true)
    try {
      await login(email.trim(), password, needsCode ? otp.trim() : undefined)
      toast.success('Welcome back!')
      navigate(location.state?.from?.pathname || '/', { replace: true })
    } catch (err) {
      if (err.response?.headers?.['x-mfa-required']) setNeedsCode(true)
      setError(extractErrorMessage(err))
    } finally { setIsSubmitting(false) }
  }

  return (
    <AuthShell>
      <h1 className="font-display text-3xl text-ink">Sign in</h1>
      <p className="text-sm text-ink-muted mt-1.5 mb-7">Use the email you registered with.</p>
      <form onSubmit={handleSubmit} className="flex flex-col gap-4">
        {error && <div role="alert" className="bg-match-low/10 border border-match-low/30 text-match-low text-sm rounded-lg px-3 py-2">{error}</div>}
        <Field label="Email" required><Input autoFocus type="email" autoComplete="email" value={email} onChange={(e) => setEmail(e.target.value)} placeholder="you@company.com" required /></Field>
        <Field label="Password" required>
          <div className="relative">
            <Input type={showPassword ? 'text' : 'password'} autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} required className="pr-10" />
            <button type="button" onClick={() => setShowPassword((v) => !v)} className="absolute right-3 top-1/2 -translate-y-1/2 text-ink-faint hover:text-ink-muted" aria-label={showPassword ? 'Hide password' : 'Show password'}>{showPassword ? <EyeOff size={16} /> : <Eye size={16} />}</button>
          </div>
        </Field>
        {needsCode && (
          <Field label="Authentication code" required hint="The 6-digit code from your authenticator app, or one of your recovery codes.">
            <Input autoFocus inputMode="numeric" autoComplete="one-time-code" value={otp} onChange={(e) => setOtp(e.target.value)} maxLength={40} required />
          </Field>
        )}
        <div className="flex justify-end -mt-2"><Link to="/forgot-password" className="text-sm text-ink-muted underline underline-offset-4 hover:text-ink">Forgot password?</Link></div>
        <Button type="submit" icon={LogIn} loading={isSubmitting} size="lg" className="w-full">Sign in</Button>
      </form>
      <p className="text-sm text-ink-muted mt-6">New here? <Link to="/register" className="text-accent font-semibold underline underline-offset-4 hover:text-accent-hover">Create an account</Link></p>
    </AuthShell>
  )
}
