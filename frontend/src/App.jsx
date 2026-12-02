import React, { Suspense, lazy } from 'react'
import { Routes, Route } from 'react-router-dom'
import AppLayout from './components/layout/AppLayout'
import ProtectedRoute from './components/layout/ProtectedRoute'
import { LoadingState } from './components/ui/States'
import LoginPage from './pages/LoginPage'
import RegisterPage from './pages/RegisterPage'
import ForgotPasswordPage from './pages/ForgotPasswordPage'
import ResetPasswordPage from './pages/ResetPasswordPage'
import NotFoundPage from './pages/NotFoundPage'

// Route-level code splitting keeps the first load small.
const DashboardPage = lazy(() => import('./pages/DashboardPage'))
const ProfilePage = lazy(() => import('./pages/employee/ProfilePage'))
const SkillsPage = lazy(() => import('./pages/employee/SkillsPage'))
const DocumentsPage = lazy(() => import('./pages/employee/DocumentsPage'))
const RequestsPage = lazy(() => import('./pages/employee/RequestsPage'))
const ProblemsPage = lazy(() => import('./pages/employer/ProblemsPage'))
const ProblemFormPage = lazy(() => import('./pages/employer/ProblemFormPage'))
const ProblemDetailPage = lazy(() => import('./pages/employer/ProblemDetailPage'))
const TalentPage = lazy(() => import('./pages/employer/TalentPage'))
const TalentDetailPage = lazy(() => import('./pages/employer/TalentDetailPage'))
const AllocationsPage = lazy(() => import('./pages/employer/AllocationsPage'))
const RankingModelPage = lazy(() => import('./pages/employer/RankingModelPage'))
const TodayPage = lazy(() => import('./pages/employee/TodayPage'))
const ProjectsPage = lazy(() => import('./pages/ProjectsPage'))
const PlanPage = lazy(() => import('./pages/PlanPage'))
const AccountPage = lazy(() => import('./pages/AccountPage'))
const AdminUsersPage = lazy(() => import('./pages/admin/AdminUsersPage'))
const AdminAuditPage = lazy(() => import('./pages/admin/AdminAuditPage'))

const employee = (page) => <ProtectedRoute roles={['EMPLOYEE']}>{page}</ProtectedRoute>
const admin = (page) => <ProtectedRoute roles={['ADMIN']}>{page}</ProtectedRoute>
const participant = (page) => <ProtectedRoute roles={['EMPLOYEE', 'EMPLOYER']}>{page}</ProtectedRoute>
const employer = (page) => <ProtectedRoute roles={['EMPLOYER']}>{page}</ProtectedRoute>

export default function App() {
  return (
    <Suspense fallback={<div className="h-screen flex items-center justify-center bg-bg"><LoadingState label="Loading…" /></div>}>
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/register" element={<RegisterPage />} />
        <Route path="/forgot-password" element={<ForgotPasswordPage />} />
        <Route path="/reset-password" element={<ResetPasswordPage />} />
        <Route element={<ProtectedRoute><AppLayout /></ProtectedRoute>}>
          <Route path="/" element={<DashboardPage />} />
          <Route path="/profile" element={employee(<ProfilePage />)} />
          <Route path="/skills" element={employee(<SkillsPage />)} />
          <Route path="/documents" element={employee(<DocumentsPage />)} />
          <Route path="/requests" element={employee(<RequestsPage />)} />
          <Route path="/today" element={employee(<TodayPage />)} />
          <Route path="/plans" element={participant(<ProjectsPage />)} />
          <Route path="/plans/:id" element={participant(<PlanPage />)} />
          <Route path="/problems" element={employer(<ProblemsPage />)} />
          <Route path="/problems/new" element={employer(<ProblemFormPage />)} />
          <Route path="/problems/:id" element={employer(<ProblemDetailPage />)} />
          <Route path="/talent" element={employer(<TalentPage />)} />
          <Route path="/talent/:id" element={employer(<TalentDetailPage />)} />
          <Route path="/allocations" element={employer(<AllocationsPage />)} />
          <Route path="/ranking-model" element={employer(<RankingModelPage />)} />
          <Route path="/account" element={<AccountPage />} />
          <Route path="/admin/users" element={admin(<AdminUsersPage />)} />
          <Route path="/admin/audit" element={admin(<AdminAuditPage />)} />
        </Route>
        <Route path="*" element={<NotFoundPage />} />
      </Routes>
    </Suspense>
  )
}
