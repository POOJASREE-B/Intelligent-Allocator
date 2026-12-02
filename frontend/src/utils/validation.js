// Frontend pre-checks that mirror the backend rules (backend/app/security.py, schemas.py) so people get instant feedback.
// The backend remains the authority and re-validates everything.
export const EMAIL_MAX = 254
export const PASSWORD_MIN = 8
export const PASSWORD_MAX = 128

const LOCAL_ATOM = /^[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+$/
const DOMAIN_LABEL = /^[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?$/

/** Returns an error message, or '' when the address looks valid. */
export function validateEmail(raw) {
  const value = (raw ?? '').trim()
  if (!value) return 'Email is required'
  if (value.length > EMAIL_MAX) return `Email must not exceed ${EMAIL_MAX} characters`
  const at = value.indexOf('@')
  if (at < 1 || at !== value.lastIndexOf('@')) return 'Email must be a valid address'
  const local = value.slice(0, at)
  const domain = value.slice(at + 1)
  if (local.length > 64 || domain.length > 255 || !domain.includes('.')) return 'Email must be a valid address'
  if (!local.split('.').every((atom) => LOCAL_ATOM.test(atom))) return 'Email must be a valid address'
  if (!domain.split('.').every((label) => DOMAIN_LABEL.test(label))) return 'Email must be a valid address'
  return ''
}

export const PASSWORD_RULES = [
  { test: (p) => p.length >= PASSWORD_MIN, label: `${PASSWORD_MIN}+ characters` },
  { test: (p) => /[A-Z]/.test(p), label: 'an uppercase letter' },
  { test: (p) => /[a-z]/.test(p), label: 'a lowercase letter' },
  { test: (p) => /\d/.test(p), label: 'a digit' },
  { test: (p) => /[^A-Za-z0-9\s]/.test(p), label: 'a symbol' },
]
export const missingPasswordRules = (password) => PASSWORD_RULES.filter((rule) => !rule.test(password))
export const passwordTooLong = (password) => password.length > PASSWORD_MAX
