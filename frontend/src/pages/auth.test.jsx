import React from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Routes, Route } from 'react-router-dom'
import { AuthProvider } from '../context/AuthContext'
import { ToastProvider } from '../context/ToastContext'
import ProtectedRoute from '../components/layout/ProtectedRoute'
import LoginPage from './LoginPage'
import RegisterPage from './RegisterPage'
import { tokenStorage } from '../api/client'

vi.mock('../api/auth', () => ({ authApi: { login: vi.fn(), register: vi.fn(), me: vi.fn(), logout: vi.fn().mockResolvedValue({}) } }))
import { authApi } from '../api/auth'

const wrap = (ui, route = '/login') => render(
  <MemoryRouter initialEntries={[route]}><ToastProvider><AuthProvider>{ui}</AuthProvider></ToastProvider></MemoryRouter>,
)
const employee = { id: 1, email: 'e@x.io', full_name: 'Eve Employee', role: 'EMPLOYEE', company: null }

beforeEach(() => { vi.clearAllMocks(); tokenStorage.clear() })

describe('ProtectedRoute', () => {
  it('redirects unauthenticated visitors to the login page', async () => {
    wrap(<Routes><Route path="/login" element={<div>login screen</div>} /><Route path="/secret" element={<ProtectedRoute><div>secret</div></ProtectedRoute>} /></Routes>, '/secret')
    expect(await screen.findByText('login screen')).toBeInTheDocument()
    expect(screen.queryByText('secret')).toBeNull()
  })
  it('blocks a role that is not allowed', async () => {
    tokenStorage.setTokens('a', 'r')
    authApi.me.mockResolvedValue(employee)
    wrap(<Routes><Route path="/x" element={<ProtectedRoute roles={['EMPLOYER']}><div>employer area</div></ProtectedRoute>} /></Routes>, '/x')
    expect(await screen.findByText(/don't have access/i)).toBeInTheDocument()
    expect(screen.queryByText('employer area')).toBeNull()
  })
})

describe('LoginPage', () => {
  it('shows the API error message on a failed login', async () => {
    authApi.login.mockRejectedValue({ response: { status: 401, data: { detail: 'Incorrect email or password' } } })
    wrap(<Routes><Route path="/login" element={<LoginPage />} /></Routes>)
    await userEvent.type(await screen.findByLabelText(/^email/i), 'jane@x.io')
    await userEvent.type(screen.getByLabelText(/^password/i), 'wrong-pass')
    await userEvent.click(screen.getByRole('button', { name: /sign in/i }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Incorrect email or password')
  })
  it('stores the tokens and goes to the dashboard', async () => {
    authApi.login.mockResolvedValue({ access_token: 'a', refresh_token: 'r', token_type: 'bearer', expires_in: 1800 })
    authApi.me.mockResolvedValue(employee)
    wrap(<Routes><Route path="/login" element={<LoginPage />} /><Route path="/" element={<div>dashboard</div>} /></Routes>)
    await userEvent.type(await screen.findByLabelText(/^email/i), 'e@x.io')
    await userEvent.type(screen.getByLabelText(/^password/i), 'Str0ng!Passw0rd')
    await userEvent.click(screen.getByRole('button', { name: /sign in/i }))
    expect(await screen.findByText('dashboard')).toBeInTheDocument()
    expect(authApi.login).toHaveBeenCalledWith('e@x.io', 'Str0ng!Passw0rd', undefined)
    expect(tokenStorage.getAccessToken()).toBe('a'); expect(tokenStorage.getRefreshToken()).toBe('r')
  })
})

describe('RegisterPage', () => {
  const fill = async (email = 'new@x.io', password = 'Str0ng!Passw0rd') => {
    await userEvent.type(await screen.findByLabelText(/full name/i), 'Nia New')
    await userEvent.type(screen.getByLabelText(/^email/i), email)
    await userEvent.type(screen.getByLabelText(/^password/i), password)
    await userEvent.type(screen.getByLabelText(/confirm password/i), password)
  }
  it('registers an employee without asking for a company', async () => {
    authApi.register.mockResolvedValue({ access_token: 'a', refresh_token: 'r' })
    authApi.me.mockResolvedValue(employee)
    wrap(<Routes><Route path="/login" element={<RegisterPage />} /><Route path="/" element={<div>dashboard</div>} /></Routes>)
    expect(screen.queryByLabelText(/company/i)).toBeNull()
    await fill()
    await userEvent.click(screen.getByRole('button', { name: /create account/i }))
    expect(await screen.findByText('dashboard')).toBeInTheDocument()
    expect(authApi.register).toHaveBeenCalledWith({ role: 'EMPLOYEE', full_name: 'Nia New', email: 'new@x.io', password: 'Str0ng!Passw0rd', company: null })
  })
  it('requires a company for employers', async () => {
    wrap(<Routes><Route path="/login" element={<RegisterPage />} /></Routes>)
    await userEvent.click(await screen.findByRole('radio', { name: /employer/i }))
    await fill()
    await userEvent.click(screen.getByRole('button', { name: /create account/i }))
    expect(await screen.findByRole('alert')).toHaveTextContent(/company/i)
    expect(authApi.register).not.toHaveBeenCalled()
  })
  it('rejects a weak password before calling the server', async () => {
    wrap(<Routes><Route path="/login" element={<RegisterPage />} /></Routes>)
    await fill('new@x.io', 'weak')
    await userEvent.click(screen.getByRole('button', { name: /create account/i }))
    expect(await screen.findByRole('alert')).toHaveTextContent(/Password needs/)
    expect(authApi.register).not.toHaveBeenCalled()
  })
  it('offers sign-in when the email is taken', async () => {
    authApi.register.mockRejectedValue({ response: { status: 409, data: { detail: 'An account with this email already exists' } } })
    wrap(<Routes><Route path="/login" element={<RegisterPage />} /></Routes>)
    await fill()
    await userEvent.click(screen.getByRole('button', { name: /create account/i }))
    expect(await screen.findByRole('link', { name: /sign in instead/i })).toBeInTheDocument()
  })
})
