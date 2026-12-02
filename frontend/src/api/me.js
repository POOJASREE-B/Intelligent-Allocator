import { apiClient } from './client'

export const meApi = {
  summary: () => apiClient.get('/api/me/summary').then((r) => r.data),
  profile: () => apiClient.get('/api/me/profile').then((r) => r.data),
  updateProfile: (payload) => apiClient.put('/api/me/profile', payload).then((r) => r.data),
  skills: () => apiClient.get('/api/me/skills').then((r) => r.data),
  addSkill: (payload) => apiClient.post('/api/me/skills', payload).then((r) => r.data),
  updateSkill: (id, payload) => apiClient.put(`/api/me/skills/${id}`, payload).then((r) => r.data),
  deleteSkill: (id) => apiClient.delete(`/api/me/skills/${id}`).then((r) => r.data),
  documents: () => apiClient.get('/api/me/documents').then((r) => r.data),
  uploadDocument: ({ file, kind, title, sharedWithEmployers, employeeSkillId, onProgress }) => {
    const form = new FormData()
    form.append('file', file)
    if (kind) form.append('kind', kind)
    if (title) form.append('title', title)
    form.append('shared_with_employers', sharedWithEmployers ? 'true' : 'false')
    if (employeeSkillId) form.append('employee_skill_id', String(employeeSkillId))
    return apiClient.post('/api/me/documents', form, {
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 180000,                       // scans are read with OCR on the server, which can take a while
      onUploadProgress: (e) => onProgress?.(e.total ? e.loaded / e.total : 0),
    }).then((r) => r.data)
  },
  updateDocument: (id, payload) => apiClient.patch(`/api/me/documents/${id}`, payload).then((r) => r.data),
  deleteDocument: (id) => apiClient.delete(`/api/me/documents/${id}`).then((r) => r.data),
  suggestions: () => apiClient.get('/api/me/suggestions').then((r) => r.data),
  allocations: () => apiClient.get('/api/me/allocations').then((r) => r.data),
  respond: (id, accept) => apiClient.post(`/api/me/allocations/${id}/respond`, { accept }).then((r) => r.data),
}
