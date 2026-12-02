import { apiClient } from './client'

export const notificationsApi = {
  list: () => apiClient.get('/api/notifications').then((r) => r.data),
  read: (id) => apiClient.post(`/api/notifications/${id}/read`).then((r) => r.data),
  readAll: () => apiClient.post('/api/notifications/read-all').then((r) => r.data),
}
