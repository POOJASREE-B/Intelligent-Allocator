import React, { createContext, useContext, useEffect, useState, useCallback } from 'react'
import { authApi } from '../api/auth'
import { tokenStorage, SESSION_ENDED_EVENT } from '../api/client'

const AuthContext = createContext(null)

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null)
  const [isLoading, setIsLoading] = useState(true)

  const loadCurrentUser = useCallback(async () => {
    if (!tokenStorage.getAccessToken()) { setIsLoading(false); return }
    try { setUser(await authApi.me()) }
    catch { tokenStorage.clear(); setUser(null) }
    finally { setIsLoading(false) }
  }, [])
  useEffect(() => { loadCurrentUser() }, [loadCurrentUser])
  useEffect(() => {
    const ended = () => setUser(null)
    window.addEventListener(SESSION_ENDED_EVENT, ended)
    return () => window.removeEventListener(SESSION_ENDED_EVENT, ended)
  }, [])

  const startSession = async (tokens) => {
    tokenStorage.setTokens(tokens.access_token, tokens.refresh_token)
    const me = await authApi.me()
    setUser(me)
    return me
  }
  const login = async (email, password, otp) => startSession(await authApi.login(email, password, otp))
  const register = async (payload) => startSession(await authApi.register(payload))
  const logout = () => {
    const refreshToken = tokenStorage.getRefreshToken()
    if (refreshToken) authApi.logout(refreshToken).catch(() => {})   // best effort: revokes the token server-side
    tokenStorage.clear()
    setUser(null)
  }
  /** Password change and sign-out-everywhere return fresh tokens for this device; store them so this device stays signed in. */
  const replaceTokens = (tokens) => tokenStorage.setTokens(tokens.access_token, tokens.refresh_token)
  const hasRole = (...roles) => !!user && roles.includes(user.role)

  return <AuthContext.Provider value={{ user, isLoading, login, register, logout, hasRole, replaceTokens }}>{children}</AuthContext.Provider>
}

export function useAuth() {
  const context = useContext(AuthContext)
  if (!context) throw new Error('useAuth must be used within an AuthProvider')
  return context
}
