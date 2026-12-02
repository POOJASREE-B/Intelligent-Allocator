import { apiClient } from './client'

const base = (id) => `/api/allocations/${id}/plan`

export const plansApi = {
  get: (id) => apiClient.get(base(id)).then((r) => r.data),
  history: (id) => apiClient.get(`${base(id)}/history`).then((r) => r.data),
  addExtra: (id, payload) => apiClient.post(`${base(id)}/extra`, payload).then((r) => r.data),
  addTask: (id, payload) => apiClient.post(`${base(id)}/tasks`, payload).then((r) => r.data),
  updateTask: (id, taskId, payload) => apiClient.patch(`${base(id)}/tasks/${taskId}`, payload).then((r) => r.data),
  deleteTask: (id, taskId) => apiClient.delete(`${base(id)}/tasks/${taskId}`).then((r) => r.data),
  schedule: (id) => apiClient.post(`${base(id)}/schedule`).then((r) => r.data),
  submit: (id) => apiClient.post(`${base(id)}/submit`).then((r) => r.data),
  review: (id, decision, comment) => apiClient.post(`${base(id)}/review`, { decision, comment: comment || null }).then((r) => r.data),
  checkIn: (id, taskId, payload) => apiClient.post(`${base(id)}/tasks/${taskId}/check-in`, payload).then((r) => r.data),
  // The export needs the sign-in header, so it is fetched and handed to the browser as a file instead of being a plain link.
  exportCsv: async (id) => {
    const response = await apiClient.get(`${base(id)}/export.csv`, { responseType: 'blob' })
    const url = URL.createObjectURL(response.data)
    const link = document.createElement('a')
    link.href = url
    link.download = `plan-${id}.csv`
    document.body.appendChild(link)
    link.click()
    link.remove()
    URL.revokeObjectURL(url)
  },
  comments: (id, taskId) => apiClient.get(`${base(id)}/tasks/${taskId}/comments`).then((r) => r.data),
  addComment: (id, taskId, body) => apiClient.post(`${base(id)}/tasks/${taskId}/comments`, { body }).then((r) => r.data),
  complete: (id, force) => apiClient.post(`/api/allocations/${id}/complete`, null, { params: { force } }).then((r) => r.data),
  weeks: (id) => apiClient.get(`/api/allocations/${id}/weeks`).then((r) => r.data),
  proposeWeek: (id, week) => apiClient.post(`/api/allocations/${id}/weeks/propose`, null, { params: week ? { week } : {} }).then((r) => r.data),
  addGoal: (id, payload) => apiClient.post(`/api/allocations/${id}/weeks/goals`, payload).then((r) => r.data),
  editGoal: (id, goalId, payload) => apiClient.patch(`/api/allocations/${id}/weeks/goals/${goalId}`, payload).then((r) => r.data),
  deleteGoal: (id, goalId) => apiClient.delete(`/api/allocations/${id}/weeks/goals/${goalId}`).then((r) => r.data),
  proposeTasks: (id, week) => apiClient.post(`/api/allocations/${id}/weeks/propose-tasks`, null, { params: week ? { week } : {} }).then((r) => r.data),
  planner: (days = 7) => apiClient.get('/api/me/planner', { params: { days } }).then((r) => r.data),
  overview: () => apiClient.get('/api/plans/overview').then((r) => r.data),
}
