import { apiClient } from './client'

export const authApi = {
  login: (email, password, otp) => apiClient.post('/api/auth/login', { email, password, ...(otp ? { otp } : {}) }).then((r) => r.data),
  register: (payload) => apiClient.post('/api/auth/register', payload).then((r) => r.data),
  logout: (refreshToken) => apiClient.post('/api/auth/logout', { refresh_token: refreshToken }).then((r) => r.data),
  changePassword: (current_password, new_password) => apiClient.post('/api/auth/change-password', { current_password, new_password }).then((r) => r.data),
  logoutAll: () => apiClient.post('/api/auth/logout-all').then((r) => r.data),
  forgotPassword: (email) => apiClient.post('/api/auth/forgot-password', { email }).then((r) => r.data),
  resetPassword: (token, password) => apiClient.post('/api/auth/reset-password', { token, password }).then((r) => r.data),
  me: () => apiClient.get('/api/auth/me').then((r) => r.data),
}
