import React from 'react'
import { describe, it, expect, vi } from 'vitest'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { ToastProvider } from '../context/ToastContext'

vi.mock('../context/AuthContext', () => ({ useAuth: () => ({ user: { email: 'a@example.com', role: 'EMPLOYEE' }, replaceTokens: vi.fn() }) }))
vi.mock('../api/account', () => ({ accountApi: { mfa: vi.fn(), mfaSetup: vi.fn(), mfaEnable: vi.fn(), mfaDisable: vi.fn(), mfaRecoveryCodes: vi.fn(), exportData: vi.fn(), deleteAccount: vi.fn() } }))
import { accountApi } from '../api/account'
import AccountPage from './AccountPage'

describe('two-factor set-up on the account page', () => {
  it('shows the key, turns it on with a code and then shows the recovery codes once', async () => {
    accountApi.mfa.mockResolvedValue({ enabled: false, recovery_codes_left: 0 })
    accountApi.mfaSetup.mockResolvedValue({ secret: 'JBSWY3DPEHPK3PXP', otpauth_uri: 'otpauth://totp/x' })
    accountApi.mfaEnable.mockResolvedValue({ recovery_codes: ['aaaa-bbbb-cccc-dddd', 'eeee-ffff-0000-1111'], tokens: { access_token: 'a', refresh_token: 'r' } })
    render(<MemoryRouter><ToastProvider><AccountPage /></ToastProvider></MemoryRouter>)
    await userEvent.click(await screen.findByRole('button', { name: /^set up$/i }))
    expect(await screen.findByTestId('mfa-secret')).toHaveTextContent('JBSWY3DPEHPK3PXP')
    await userEvent.type(screen.getByLabelText(/enter the 6-digit code/i), '654321')
    await userEvent.click(screen.getByRole('button', { name: /turn on/i }))
    await waitFor(() => expect(accountApi.mfaEnable).toHaveBeenCalledWith('654321'))
    const list = await screen.findByRole('list', { name: /recovery codes/i })
    expect(within(list).getAllByRole('listitem')).toHaveLength(2)
  })
})
