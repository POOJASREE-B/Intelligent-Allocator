import { apiClient } from './client'

export const employerApi = {
  summary: () => apiClient.get('/api/employer/summary').then((r) => r.data),
  directory: (params) => apiClient.get('/api/employees', { params, paramsSerializer: { indexes: null } }).then((r) => r.data),
  employee: (id) => apiClient.get(`/api/employees/${id}`).then((r) => r.data),
  problems: () => apiClient.get('/api/problems').then((r) => r.data),
  problem: (id) => apiClient.get(`/api/problems/${id}`).then((r) => r.data),
  createProblem: (payload) => apiClient.post('/api/problems', payload).then((r) => r.data),
  updateProblem: (id, payload) => apiClient.put(`/api/problems/${id}`, payload).then((r) => r.data),
  deleteProblem: (id) => apiClient.delete(`/api/problems/${id}`).then((r) => r.data),
  blueprintPreview: (payload) => apiClient.post('/api/problems/blueprint-preview', payload).then((r) => r.data),
  blueprint: (id) => apiClient.get(`/api/problems/${id}/blueprint`).then((r) => r.data),
  preview: (payload) => apiClient.post('/api/matching/preview', payload).then((r) => r.data),
  matches: (id, params) => apiClient.get(`/api/problems/${id}/matches`, { params }).then((r) => r.data),
  allocate: (problemId, payload) => apiClient.post(`/api/problems/${problemId}/allocations`, payload).then((r) => r.data),
  allocations: () => apiClient.get('/api/allocations').then((r) => r.data),
  problemAllocations: (id) => apiClient.get(`/api/problems/${id}/allocations`).then((r) => r.data),
  cancel: (id) => apiClient.post(`/api/allocations/${id}/cancel`).then((r) => r.data),
  rankingModel: () => apiClient.get('/api/ranking-model').then((r) => r.data),
  complete: (id) => apiClient.post(`/api/allocations/${id}/complete`).then((r) => r.data),
}
