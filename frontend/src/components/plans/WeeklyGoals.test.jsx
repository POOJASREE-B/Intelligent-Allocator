import React from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { ToastProvider } from '../../context/ToastContext'
import WeeklyGoals from './WeeklyGoals'

vi.mock('../../api/plans', () => ({ plansApi: { weeks: vi.fn(), proposeWeek: vi.fn(), addGoal: vi.fn(), editGoal: vi.fn(), deleteGoal: vi.fn(), proposeTasks: vi.fn(), addTask: vi.fn() } }))
import { plansApi } from '../../api/plans'

const goal = (over = {}) => ({ id: 5, week_start: '2030-01-07', position: 1, title: 'Ship the order API', description: '', requirement_id: null, requirement: null, target_hours: 10, source: 'PLANNER',
  rationale: 'Docker is a MUST requirement. Score 9.0 of 24.0.', task_count: 2, tasks_done: 1, planned_hours: 8, done_hours: 3, status: 'IN_PROGRESS', ...over })
const weeks = (side, over = {}) => ({ allocation_id: 7, side, can_set: side === 'employer', hours_per_week: 20,
  weeks: [{ week_start: '2030-01-07', week_end: '2030-01-13', capacity_hours: 20, assigned_hours: 10, planned_hours: 8, done_hours: 3, current: false, goals: [goal()] }], ...over })

const show = () => render(<ToastProvider><WeeklyGoals allocationId="7" live onPlanChanged={() => {}} /></ToastProvider>)
beforeEach(() => vi.clearAllMocks())

describe('weekly goals', () => {
  it('shows each goal with its progress and the reason behind a planner goal', async () => {
    plansApi.weeks.mockResolvedValue(weeks('employee'))
    show()
    expect(await screen.findByText('Ship the order API')).toBeInTheDocument()
    expect(screen.getByText('In progress')).toBeInTheDocument()
    expect(screen.getByText('Planner')).toBeInTheDocument()
    expect(screen.getByText(/Docker is a MUST requirement/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /add a goal/i })).toBeNull()
  })

  it('lets the employer see the planner proposal with its explanation and use it', async () => {
    plansApi.weeks.mockResolvedValue(weeks('employer'))
    plansApi.proposeWeek.mockResolvedValue({ week_start: '2030-01-14', capacity_hours: 10, flow: 'Order of work: Docker (10 h).', left_for_later: [],
      goals: [{ requirement_id: 1, requirement: 'Docker', importance: 'MUST', title: 'Close the gap in Docker', description: 'Bring it up', target_hours: 10, rank: 1, share: 1, rationale: 'because of the gap' }],
      learned: { weights_evidence: 'Starting value 3.0 : 1.', duration_factor: 1, duration_evidence: 'No finished tasks yet.' } })
    plansApi.addGoal.mockResolvedValue({})
    show()
    await userEvent.click(await screen.findByRole('button', { name: /plan the week with the planner/i }))
    expect(await screen.findByText(/Close the gap in Docker/)).toBeInTheDocument()
    expect(screen.getByText(/Starting value 3.0/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /use these goals/i }))
    expect(plansApi.addGoal).toHaveBeenCalledWith('7', expect.objectContaining({ week_start: '2030-01-14', source: 'PLANNER', target_hours: 10, rationale: 'because of the gap' }))
  })

  it('lets the employee turn goals into tasks that are linked to the goal', async () => {
    plansApi.weeks.mockResolvedValue(weeks('employee'))
    plansApi.proposeTasks.mockResolvedValue({ week_start: '2030-01-07', unplaced_hours: 0, notes: [], tasks: [
      { weekly_goal_id: 5, goal_title: 'Ship the order API', title: 'Apply Docker on the project', description: 'd', planned_date: '2030-01-08', estimated_hours: 4, rationale: 'Tuesday has 4 h free.' }] })
    plansApi.addTask.mockResolvedValue({})
    show()
    await userEvent.click(await screen.findByRole('button', { name: /plan my days from these goals/i }))
    await userEvent.click(await screen.findByRole('button', { name: /add these to my plan/i }))
    expect(plansApi.addTask).toHaveBeenCalledWith('7', expect.objectContaining({ weekly_goal_id: 5, planned_date: '2030-01-08', estimated_hours: 4 }))
  })
})
