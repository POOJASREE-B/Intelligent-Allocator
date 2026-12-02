import React from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { ToastProvider } from '../context/ToastContext'

const login = vi.fn()
vi.mock('../context/AuthContext', () => ({ useAuth: () => ({ user: null, login, replaceTokens: vi.fn() }) }))
vi.mock('../components/auth/AuthShell', () => ({ default: ({ children }) => <div>{children}</div> }))
import LoginPage from './LoginPage'

beforeEach(() => vi.clearAllMocks())

describe('sign-in with two-factor authentication', () => {
  it('asks for the code only after the server says a second step exists, then sends it', async () => {
    login.mockRejectedValueOnce({ response: { status: 401, headers: { 'x-mfa-required': 'true' }, data: { detail: 'Enter the 6-digit code from your authenticator app, or a recovery code.' } } })
    login.mockResolvedValueOnce({})
    render(<MemoryRouter><ToastProvider><LoginPage /></ToastProvider></MemoryRouter>)
    expect(screen.queryByLabelText(/authentication code/i)).not.toBeInTheDocument()
    await userEvent.type(screen.getByLabelText(/^email/i), 'a@example.com')
    await userEvent.type(document.querySelector('input[autocomplete=current-password]'), 'Str0ng!Passw0rd')
    await userEvent.click(screen.getByRole('button', { name: /sign in/i }))
    const field = await screen.findByLabelText(/authentication code/i)
    expect(login).toHaveBeenLastCalledWith('a@example.com', 'Str0ng!Passw0rd', undefined)
    await userEvent.type(field, '123456')
    await userEvent.click(screen.getByRole('button', { name: /sign in/i }))
    await waitFor(() => expect(login).toHaveBeenLastCalledWith('a@example.com', 'Str0ng!Passw0rd', '123456'))
  })
})
