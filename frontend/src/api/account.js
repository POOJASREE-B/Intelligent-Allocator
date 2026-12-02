import { apiClient, downloadFile } from './client'

export const accountApi = {
  exportData: () => downloadFile('/api/account/export', 'my-data.json'),
  deleteAccount: (password) => apiClient.delete('/api/account', { data: { password } }).then((r) => r.data),
  mfa: () => apiClient.get('/api/account/mfa').then((r) => r.data),
  mfaSetup: () => apiClient.post('/api/account/mfa/setup').then((r) => r.data),
  mfaEnable: (code) => apiClient.post('/api/account/mfa/enable', { code }).then((r) => r.data),
  mfaRecoveryCodes: (code) => apiClient.post('/api/account/mfa/recovery-codes', { code }).then((r) => r.data),
  mfaDisable: (password, code) => apiClient.post('/api/account/mfa/disable', { password, code }).then((r) => r.data),
}
