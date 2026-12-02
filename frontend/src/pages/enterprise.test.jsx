import React from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor, act } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Routes, Route } from 'react-router-dom'
import { AuthProvider } from '../context/AuthContext'
import { ToastProvider } from '../context/ToastContext'
import ProtectedRoute from '../components/layout/ProtectedRoute'
import ForgotPasswordPage from './ForgotPasswordPage'
import ResetPasswordPage from './ResetPasswordPage'
import AccountPage from './AccountPage'
import AdminUsersPage from './admin/AdminUsersPage'
import { tokenStorage, SESSION_ENDED_EVENT } from '../api/client'
import { utcDateTime } from '../utils/format'

vi.mock('../api/auth', () => ({ authApi: {
  login: vi.fn(), register: vi.fn(), me: vi.fn(), logout: vi.fn().mockResolvedValue({}),
  forgotPassword: vi.fn(), resetPassword: vi.fn(), changePassword: vi.fn(), logoutAll: vi.fn(),
} }))
vi.mock('../api/account', () => ({ accountApi: { exportData: vi.fn(), deleteAccount: vi.fn(), mfa: vi.fn().mockResolvedValue({ enabled: false, recovery_codes_left: 0 }) } }))
vi.mock('../api/admin', () => ({ adminApi: { summary: vi.fn(), users: vi.fn(), deactivate: vi.fn(), reactivate: vi.fn(), audit: vi.fn() } }))
import { authApi } from '../api/auth'
import { accountApi } from '../api/account'
import { adminApi } from '../api/admin'

const wrap = (ui, route) => render(<MemoryRouter initialEntries={[route]}><ToastProvider><AuthProvider>{ui}</AuthProvider></ToastProvider></MemoryRouter>)
const admin = { id: 1, email: 'root@x.io', full_name: 'Ada Admin', role: 'ADMIN', company: null }
const employee = { id: 2, email: 'e@x.io', full_name: 'Eve', role: 'EMPLOYEE', company: null }

beforeEach(() => { vi.clearAllMocks(); tokenStorage.clear(); window.history.replaceState(null, '', '/') })

describe('forgot password', () => {
  it('shows the same neutral message whatever the address', async () => {
    authApi.forgotPassword.mockResolvedValue({ message: 'x' })
    wrap(<Routes><Route path="/forgot-password" element={<ForgotPasswordPage />} /></Routes>, '/forgot-password')
    await userEvent.type(await screen.findByLabelText(/^email/i), 'nobody@x.io')
    await userEvent.click(screen.getByRole('button', { name: /send reset link/i }))
    expect(await screen.findByRole('status')).toHaveTextContent(/if that address belongs to an account/i)
  })
  it('does not call the server for an invalid address', async () => {
    wrap(<Routes><Route path="/forgot-password" element={<ForgotPasswordPage />} /></Routes>, '/forgot-password')
    await userEvent.type(await screen.findByLabelText(/^email/i), 'not-an-email')
    await userEvent.click(screen.getByRole('button', { name: /send reset link/i }))
    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(authApi.forgotPassword).not.toHaveBeenCalled()
  })
})

describe('reset password', () => {
  it('asks for a new link when the token is missing', async () => {
    wrap(<Routes><Route path="/reset-password" element={<ResetPasswordPage />} /></Routes>, '/reset-password')
    expect(await screen.findByText(/link is incomplete/i)).toBeInTheDocument()
  })
  it('reads the token from the fragment, removes it from the address bar and sends it with the new password', async () => {
    window.history.replaceState(null, '', '/reset-password#token=abcdefghijklmnopqrstuvwxyz0123')
    authApi.resetPassword.mockResolvedValue({ message: 'ok' })
    wrap(<Routes><Route path="/reset-password" element={<ResetPasswordPage />} /><Route path="/login" element={<div>login screen</div>} /></Routes>, '/reset-password')
    await userEvent.type(await screen.findByLabelText(/^new password/i), 'An0ther!Passw0rd')
    await userEvent.type(screen.getByLabelText(/confirm new password/i), 'An0ther!Passw0rd')
    await userEvent.click(screen.getByRole('button', { name: /change password/i }))
    await waitFor(() => expect(authApi.resetPassword).toHaveBeenCalledWith('abcdefghijklmnopqrstuvwxyz0123', 'An0ther!Passw0rd'))
    expect(window.location.hash).toBe('')
    expect(await screen.findByText('login screen')).toBeInTheDocument()
  })
  it('rejects a weak or mismatched password before calling the server', async () => {
    window.history.replaceState(null, '', '/reset-password#token=abcdefghijklmnopqrstuvwxyz0123')
    wrap(<Routes><Route path="/reset-password" element={<ResetPasswordPage />} /></Routes>, '/reset-password')
    await userEvent.type(await screen.findByLabelText(/^new password/i), 'weak')
    await userEvent.type(screen.getByLabelText(/confirm new password/i), 'weak')
    await userEvent.click(screen.getByRole('button', { name: /change password/i }))
    expect(await screen.findByRole('alert')).toHaveTextContent(/needs/i)
    expect(authApi.resetPassword).not.toHaveBeenCalled()
  })
})

describe('account page', () => {
  beforeEach(() => { tokenStorage.setTokens('old-a', 'old-r'); authApi.me.mockResolvedValue(employee) })
  const open = () => wrap(<Routes><Route path="/account" element={<ProtectedRoute><AccountPage /></ProtectedRoute>} /></Routes>, '/account')

  it('stores the fresh tokens after changing the password so this device stays signed in', async () => {
    authApi.changePassword.mockResolvedValue({ access_token: 'new-a', refresh_token: 'new-r' })
    open()
    await userEvent.type(await screen.findByLabelText(/current password/i), 'Old!Passw0rd1')
    await userEvent.type(screen.getAllByLabelText(/new password/i)[0], 'An0ther!Passw0rd')
    await userEvent.type(screen.getByLabelText(/confirm new password/i), 'An0ther!Passw0rd')
    await userEvent.click(screen.getByRole('button', { name: /^change password$/i }))
    await waitFor(() => expect(tokenStorage.getAccessToken()).toBe('new-a'))
    expect(tokenStorage.getRefreshToken()).toBe('new-r')
  })
  it('shows the server message when the current password is wrong', async () => {
    authApi.changePassword.mockRejectedValue({ response: { status: 403, data: { detail: 'The current password is not correct' } } })
    open()
    await userEvent.type(await screen.findByLabelText(/current password/i), 'Wrong!Passw0rd1')
    await userEvent.type(screen.getAllByLabelText(/new password/i)[0], 'An0ther!Passw0rd')
    await userEvent.type(screen.getByLabelText(/confirm new password/i), 'An0ther!Passw0rd')
    await userEvent.click(screen.getByRole('button', { name: /^change password$/i }))
    expect(await screen.findByRole('alert')).toHaveTextContent('The current password is not correct')
    expect(tokenStorage.getAccessToken()).toBe('old-a')
  })
  it('keeps this device signed in after "sign out other devices"', async () => {
    authApi.logoutAll.mockResolvedValue({ access_token: 'fresh-a', refresh_token: 'fresh-r' })
    open()
    await userEvent.click(await screen.findByRole('button', { name: /sign out other devices/i }))
    await waitFor(() => expect(tokenStorage.getAccessToken()).toBe('fresh-a'))
  })
  it('requires a password before deleting, then signs out', async () => {
    accountApi.deleteAccount.mockResolvedValue({ message: 'gone' })
    wrap(<Routes><Route path="/account" element={<ProtectedRoute><AccountPage /></ProtectedRoute>} /><Route path="/login" element={<div>login screen</div>} /></Routes>, '/account')
    await userEvent.click(await screen.findByRole('button', { name: /delete my account/i }))
    const confirm = screen.getByRole('button', { name: /delete permanently/i })
    expect(confirm).toBeDisabled()
    await userEvent.type(screen.getByLabelText(/^password/i), 'Str0ng!Passw0rd')
    await userEvent.click(confirm)
    await waitFor(() => expect(accountApi.deleteAccount).toHaveBeenCalledWith('Str0ng!Passw0rd'))
    expect(await screen.findByText('login screen')).toBeInTheDocument()
    expect(tokenStorage.getAccessToken()).toBeNull()
  })
  it('goes back to sign-in when the server ends the session', async () => {
    wrap(<Routes><Route path="/login" element={<div>login screen</div>} /><Route path="/account" element={<ProtectedRoute><AccountPage /></ProtectedRoute>} /></Routes>, '/account')
    await screen.findByText(/signed in as/i)
    act(() => { window.dispatchEvent(new Event(SESSION_ENDED_EVENT)) })
    expect(await screen.findByText('login screen')).toBeInTheDocument()
  })
})

describe('admin', () => {
  it('is closed to non-admin roles', async () => {
    tokenStorage.setTokens('a', 'r'); authApi.me.mockResolvedValue(employee)
    wrap(<Routes><Route path="/admin/users" element={<ProtectedRoute roles={['ADMIN']}><div>admin area</div></ProtectedRoute>} /></Routes>, '/admin/users')
    expect(await screen.findByText(/don't have access/i)).toBeInTheDocument()
    expect(screen.queryByText('admin area')).toBeNull()
  })
  it('lists accounts, hides actions for self and admins, and deactivates after confirmation', async () => {
    tokenStorage.setTokens('a', 'r'); authApi.me.mockResolvedValue(admin)
    adminApi.users.mockResolvedValue({ page: 1, size: 25, total: 3, items: [
      { id: 1, email: 'root@x.io', full_name: 'Ada Admin', role: 'ADMIN', is_active: true, created_at: '2026-01-01T10:00:00', last_login_at: null },
      { id: 2, email: 'e@x.io', full_name: 'Eve', role: 'EMPLOYEE', is_active: true, created_at: '2026-01-01T10:00:00', last_login_at: '2026-01-02T10:00:00' },
      { id: 3, email: 'g@x.io', full_name: 'Gus', role: 'EMPLOYER', is_active: false, created_at: '2026-01-01T10:00:00', last_login_at: null },
    ] })
    adminApi.deactivate.mockResolvedValue({})
    wrap(<Routes><Route path="/admin/users" element={<ProtectedRoute roles={['ADMIN']}><AdminUsersPage /></ProtectedRoute>} /></Routes>, '/admin/users')
    expect(await screen.findByText('Eve')).toBeInTheDocument()
    expect(screen.getAllByRole('button', { name: /^deactivate$/i })).toHaveLength(1)     // not for the admin row, not for the inactive row
    expect(screen.getByRole('button', { name: /^reactivate$/i })).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /^deactivate$/i }))
    await userEvent.click(within_dialog('Deactivate'))
    await waitFor(() => expect(adminApi.deactivate).toHaveBeenCalledWith(2))
  })
  it('shows an error state when the list cannot load', async () => {
    tokenStorage.setTokens('a', 'r'); authApi.me.mockResolvedValue(admin)
    adminApi.users.mockRejectedValue({ response: { status: 500, data: {} } })
    wrap(<Routes><Route path="/admin/users" element={<ProtectedRoute roles={['ADMIN']}><AdminUsersPage /></ProtectedRoute>} /></Routes>, '/admin/users')
    expect(await screen.findByText(/couldn't load this/i)).toBeInTheDocument()
  })
})

function within_dialog(label) {
  const buttons = screen.getAllByRole('button', { name: new RegExp(`^${label}$`, 'i') })
  return buttons[buttons.length - 1]       // the confirm button of the open dialog comes after the row button
}

describe('utcDateTime', () => {
  it('treats zone-less API timestamps as UTC', () => {
    expect(utcDateTime('2026-03-01T12:00:00')).toBe(utcDateTime('2026-03-01T12:00:00Z'))
    expect(utcDateTime(null)).toBe('—')
  })
})
