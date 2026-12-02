import React from 'react'
import { useAuth } from '../context/AuthContext'
import EmployeeDashboard from './employee/EmployeeDashboard'
import EmployerDashboard from './employer/EmployerDashboard'
import AdminDashboard from './admin/AdminDashboard'

export default function DashboardPage() {
  const { user } = useAuth()
  if (user.role === 'ADMIN') return <AdminDashboard />
  return user.role === 'EMPLOYER' ? <EmployerDashboard /> : <EmployeeDashboard />
}
