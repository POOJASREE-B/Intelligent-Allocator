import { apiClient } from './client'

export const catalogApi = {
  info: () => apiClient.get('/api/catalog/info').then((r) => r.data),
  search: (q, limit = 8) => apiClient.get('/api/catalog/skills/search', { params: { q, limit } }).then((r) => r.data),
  skill: (id) => apiClient.get(`/api/catalog/skills/${id}`).then((r) => r.data),
  extract: (text) => apiClient.post('/api/catalog/extract', { text }).then((r) => r.data),
}
