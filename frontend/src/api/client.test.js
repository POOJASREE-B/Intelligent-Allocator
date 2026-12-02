import { describe, it, expect, beforeEach } from 'vitest'
import axios from 'axios'
import { apiClient, extractErrorMessage, tokenStorage } from './client'

const reject = (config, status, data = {}) => Promise.reject(new axios.AxiosError('failed', 'ERR_BAD_REQUEST', config, null, { status, data, config, headers: {}, statusText: '' }))
const ok = (config, data) => Promise.resolve({ data, status: 200, statusText: 'OK', headers: {}, config })

describe('extractErrorMessage', () => {
  it('reads FastAPI string details', () => {
    expect(extractErrorMessage({ response: { data: { detail: 'Incorrect email or password' } } })).toBe('Incorrect email or password')
  })
  it('joins validation errors with their field names', () => {
    const error = { response: { data: { detail: [
      { loc: ['body', 'email'], msg: 'value is not a valid email address' },
      { loc: ['body', 'password'], msg: 'Value error, Password needs a digit' },
    ] } } }
    expect(extractErrorMessage(error)).toBe('email: value is not a valid email address; password: Password needs a digit')
  })
  it('explains network and size failures, then falls back', () => {
    expect(extractErrorMessage({ code: 'ERR_NETWORK', message: 'Network Error' })).toMatch(/Cannot reach the server/)
    expect(extractErrorMessage({ response: { status: 413, data: {} } })).toBe('That file is too large.')
    expect(extractErrorMessage({})).toBe('Something went wrong. Please try again.')
  })
})

describe('apiClient', () => {
  beforeEach(() => { tokenStorage.clear() })

  it('sends the access token as a Bearer header', async () => {
    tokenStorage.setTokens('abc', 'ref')
    let seen
    apiClient.defaults.adapter = (config) => { seen = config.headers.Authorization; return ok(config, {}) }
    await apiClient.get('/api/x')
    expect(seen).toBe('Bearer abc')
  })

  it('rotates an expired token once and replays the request', async () => {
    tokenStorage.setTokens('old', 'refresh-1')
    let refreshCalls = 0
    let refreshBody
    const adapter = (config) => {
      if (config.url.endsWith('/api/auth/refresh')) { refreshCalls += 1; refreshBody = JSON.parse(config.data); return ok(config, { access_token: 'new', refresh_token: 'refresh-2' }) }
      return config.headers.Authorization === 'Bearer new' ? ok(config, { fine: true }) : reject(config, 401)
    }
    axios.defaults.adapter = adapter
    apiClient.defaults.adapter = adapter
    const [a, b] = await Promise.all([apiClient.get('/api/data'), apiClient.get('/api/other')])
    expect(a.data).toEqual({ fine: true }); expect(b.data).toEqual({ fine: true })
    expect(refreshCalls).toBe(1)                                   // parallel 401s share one rotation
    expect(refreshBody).toEqual({ refresh_token: 'refresh-1' })
    expect(tokenStorage.getAccessToken()).toBe('new')
    expect(tokenStorage.getRefreshToken()).toBe('refresh-2')
  })

  it('clears tokens when there is no refresh token', async () => {
    localStorage.setItem('ia_access_token', 'stale')
    apiClient.defaults.adapter = (config) => reject(config, 401)
    await expect(apiClient.get('/api/data')).rejects.toBeTruthy()
    expect(tokenStorage.getAccessToken()).toBeNull()
  })

  it('does not try to refresh failed logins', async () => {
    tokenStorage.setTokens('a', 'r')
    let calls = 0
    apiClient.defaults.adapter = (config) => { calls += 1; return reject(config, 401, { detail: 'Incorrect email or password' }) }
    await expect(apiClient.post('/api/auth/login', {})).rejects.toBeTruthy()
    expect(calls).toBe(1)
  })
})
