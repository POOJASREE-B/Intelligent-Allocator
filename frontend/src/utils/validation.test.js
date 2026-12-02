import { describe, it, expect } from 'vitest'
import { validateEmail, missingPasswordRules, passwordTooLong, PASSWORD_MAX } from './validation'

describe('validateEmail', () => {
  it('requires a value', () => { for (const v of [undefined, null, '', '   ']) expect(validateEmail(v)).toBe('Email is required') })
  it('accepts legitimate addresses', () => {
    for (const v of ['first.last@sub.example.co.in', 'user+tag@example.com', "o'brien@example.org", '  padded@x.io  ']) expect(validateEmail(v), v).toBe('')
  })
  it('rejects malformed addresses', () => {
    for (const v of ['plainaddress', '@no-local.com', 'two@@at.com', 'spaces in@x.io', 'a..b@x.com', 'x@-bad.com', 'x@.com', 'x@localhost']) expect(validateEmail(v), v).toBe('Email must be a valid address')
  })
})

describe('password rules', () => {
  it('lists what is missing', () => {
    expect(missingPasswordRules('abc').map((r) => r.label)).toEqual(['8+ characters', 'an uppercase letter', 'a digit', 'a symbol'])
    expect(missingPasswordRules('Str0ng!Passw0rd')).toEqual([])
  })
  it('caps the length at the backend limit', () => {
    expect(passwordTooLong('a'.repeat(PASSWORD_MAX))).toBe(false)
    expect(passwordTooLong('a'.repeat(PASSWORD_MAX + 1))).toBe(true)
  })
})
