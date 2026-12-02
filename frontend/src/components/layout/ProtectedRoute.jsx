import React from 'react'
import { Navigate, useLocation } from 'react-router-dom'
import { useAuth } from '../../context/AuthContext'
import { LoadingState } from '../ui/States'

export default function ProtectedRoute({ children, roles }) {
  const { user, isLoading } = useAuth()
  const location = useLocation()
  if (isLoading) return <div className="h-screen flex items-center justify-center bg-bg"><LoadingState label="Loading your workspace…" /></div>
  if (!user) return <Navigate to="/login" state={{ from: location }} replace />
  if (roles && !roles.includes(user.role)) {
    return <div className="py-20 text-center"><h1 className="font-display font-semibold text-xl text-ink mb-2">You don't have access to this page</h1><p className="text-ink-muted text-sm">This area requires a different role than your account has.</p></div>
  }
  return children
}
