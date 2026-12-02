import axios from 'axios'

// Empty = same origin: Vite's dev proxy or the production web server forwards /api to the backend. Set VITE_API_BASE_URL only
// when the API lives on a different address.
export const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/$/, '')
const ACCESS_TOKEN_KEY = 'ia_access_token'
const REFRESH_TOKEN_KEY = 'ia_refresh_token'

export const tokenStorage = {
  getAccessToken: () => localStorage.getItem(ACCESS_TOKEN_KEY),
  getRefreshToken: () => localStorage.getItem(REFRESH_TOKEN_KEY),
  setTokens: (access, refresh) => { localStorage.setItem(ACCESS_TOKEN_KEY, access); localStorage.setItem(REFRESH_TOKEN_KEY, refresh) },
  clear: () => { localStorage.removeItem(ACCESS_TOKEN_KEY); localStorage.removeItem(REFRESH_TOKEN_KEY) },
}

export const apiClient = axios.create({ baseURL: API_BASE_URL, headers: { 'Content-Type': 'application/json' } })

apiClient.interceptors.request.use((config) => {
  const token = tokenStorage.getAccessToken()
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

/** The session was ended on the server (signed out everywhere, account deactivated, token expired): the app listens and goes to sign-in. */
export const SESSION_ENDED_EVENT = 'ia:session-ended'
const announceSessionEnd = () => window.dispatchEvent(new Event(SESSION_ENDED_EVENT))

// One refresh at a time: parallel 401s share a single in-flight rotation, because refresh tokens are single-use.
let refreshInFlight = null
apiClient.interceptors.response.use(
  (response) => response,
  async (error) => {
    const original = error.config
    const status = error.response?.status
    const isAuthEndpoint = original?.url?.startsWith('/api/auth/')
    if (status === 401 && original && !original._retry && !isAuthEndpoint) {
      original._retry = true
      const refreshToken = tokenStorage.getRefreshToken()
      if (!refreshToken) { tokenStorage.clear(); announceSessionEnd(); return Promise.reject(error) }
      try {
        if (!refreshInFlight) {
          refreshInFlight = axios.post(`${API_BASE_URL}/api/auth/refresh`, { refresh_token: refreshToken }).finally(() => { refreshInFlight = null })
        }
        const { data } = await refreshInFlight
        tokenStorage.setTokens(data.access_token, data.refresh_token)
        original.headers.Authorization = `Bearer ${data.access_token}`
        return apiClient(original)
      } catch (refreshError) {
        tokenStorage.clear()
        announceSessionEnd()
        return Promise.reject(refreshError)
      }
    }
    return Promise.reject(error)
  },
)

/** FastAPI sends {detail: "text"} for HTTP errors and {detail: [{loc, msg}, ...]} for validation errors. */
export function extractErrorMessage(error) {
  const detail = error?.response?.data?.detail
  if (typeof detail === 'string') return detail
  if (Array.isArray(detail) && detail.length) {
    return detail.map((item) => {
      const field = Array.isArray(item.loc) ? item.loc.filter((part) => part !== 'body').join('.') : ''
      const message = (item.msg || 'Invalid value').replace(/^Value error, /, '')
      return field ? `${field}: ${message}` : message
    }).join('; ')
  }
  if (error?.response?.status === 413) return 'That file is too large.'
  if (error?.response?.status === 429) return error.response.data?.detail || 'Too many attempts. Please wait a moment.'
  if (error?.response?.status >= 500 && !error.response.data?.detail) return 'The server had a problem. Please try again.'
  if (error?.code === 'ERR_NETWORK' || error?.code === 'ECONNABORTED') return 'Cannot reach the server. Check your connection and that the backend is running.'
  if (error?.message) return error.message
  return 'Something went wrong. Please try again.'
}

/** Authenticated file download (the browser cannot attach the Bearer header to a plain link). */
export async function downloadFile(url, fallbackName = 'download') {
  const response = await apiClient.get(url, { responseType: 'blob' })
  const disposition = response.headers['content-disposition'] || ''
  const match = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(disposition)
  const name = match ? decodeURIComponent(match[1]) : fallbackName
  const href = URL.createObjectURL(response.data)
  const anchor = document.createElement('a')
  anchor.href = href
  anchor.download = name
  document.body.appendChild(anchor)
  anchor.click()
  anchor.remove()
  setTimeout(() => URL.revokeObjectURL(href), 1000)
}
