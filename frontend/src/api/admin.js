import { apiClient } from './client'

const clean = (params) => Object.fromEntries(Object.entries(params).filter(([, v]) => v !== '' && v != null))

export const adminApi = {
  summary: () => apiClient.get('/api/admin/summary').then((r) => r.data),
  users: (params) => apiClient.get('/api/admin/users', { params: clean(params) }).then((r) => r.data),
  deactivate: (id) => apiClient.post(`/api/admin/users/${id}/deactivate`).then((r) => r.data),
  reactivate: (id) => apiClient.post(`/api/admin/users/${id}/reactivate`).then((r) => r.data),
  resetTwoFactor: (id) => apiClient.post(`/api/admin/users/${id}/reset-two-factor`).then((r) => r.data),
  audit: (params) => apiClient.get('/api/admin/audit', { params: clean(params) }).then((r) => r.data),
}
