import React from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { ToastProvider } from '../context/ToastContext'
import PlanPage from './PlanPage'

vi.mock('../api/plans', () => ({ plansApi: {
  get: vi.fn(), addTask: vi.fn(), updateTask: vi.fn(), deleteTask: vi.fn(), schedule: vi.fn(), submit: vi.fn(), review: vi.fn(),
  checkIn: vi.fn(), exportCsv: vi.fn(), addExtra: vi.fn(),
  history: vi.fn(() => Promise.resolve([])),
  weeks: vi.fn(() => Promise.resolve({ allocation_id: 7, side: 'employee', can_set: false, hours_per_week: 20, weeks: [] })),
} }))
import { plansApi } from '../api/plans'

const task = (over = {}) => ({ id: 1, title: 'Train the baseline model', description: 'Logistic regression on the cleaned set', planned_date: '2030-01-08',
  estimated_hours: 2, status: 'TODO', completed_at: null, actual_hours: null, completion_note: null, overdue: false, ...over })
const plan = (over = {}) => ({ allocation_id: 7, problem_title: 'Churn prediction', employee_name: 'Dana Dev', company: 'Acme Ltd', hours_per_week: 20, daily_hours: 4,
  start_date: '2030-01-07', end_date: '2030-01-25', allocation_status: 'ACCEPTED', side: 'employee', status: 'DRAFT', visible: true, revision: 1,
  submitted_at: null, reviewed_at: null, reviewer_comment: null, approved_at: null, modified_since_approval: false, tasks: [task()],
  summary: { tasks_total: 1, tasks_done: 0, unscheduled: 0, overdue: 0, planned_hours: 2, done_hours: 0, spent_hours: 0, percent: 0 },
  can_edit: true, can_submit: true, can_review: false, can_check_in: false, ...over })

const show = () => render(<MemoryRouter initialEntries={['/plans/7']}><ToastProvider><Routes><Route path="/plans/:id" element={<PlanPage />} /></Routes></ToastProvider></MemoryRouter>)

beforeEach(() => vi.clearAllMocks())

describe('employee view', () => {
  it('shows the tasks by day with the daily limit and lets the plan be sent for approval', async () => {
    plansApi.get.mockResolvedValue(plan())
    plansApi.submit.mockResolvedValue(plan({ status: 'SUBMITTED', can_submit: false }))
    show()
    expect(await screen.findByText('Train the baseline model')).toBeInTheDocument()
    expect(screen.getByText(/up to 4 h a working day/i)).toBeInTheDocument()
    expect(screen.getByText('Draft')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /send for approval/i }))
    expect(await screen.findByText('Waiting for approval')).toBeInTheDocument()
    expect(plansApi.submit).toHaveBeenCalledWith('7')
  })

  it('does not offer to send an unscheduled plan, and places tasks with one click', async () => {
    plansApi.get.mockResolvedValue(plan({ tasks: [task({ planned_date: null })], can_submit: false }))
    plansApi.schedule.mockResolvedValue(plan({ can_submit: true }))
    show()
    expect(await screen.findByText('No day yet')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /send for approval/i })).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /fit into my days/i }))
    expect(await screen.findByRole('button', { name: /send for approval/i })).toBeInTheDocument()
  })

  it('shows what the employer asked to change', async () => {
    plansApi.get.mockResolvedValue(plan({ status: 'CHANGES_REQUESTED', reviewer_comment: 'Split day one in two' }))
    show()
    expect(await screen.findByText(/split day one in two/i)).toBeInTheDocument()
    expect(screen.getByText('Changes requested')).toBeInTheDocument()
  })

  it('adds a task through the form and refuses estimates above one working day', async () => {
    plansApi.get.mockResolvedValue(plan({ tasks: [] , can_submit: false }))
    plansApi.addTask.mockResolvedValue(plan())
    show()
    await userEvent.click((await screen.findAllByRole('button', { name: /add (the first )?task/i }))[0])
    const dialog = await screen.findByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText(/what will you do/i), 'Write the data loader')
    const hours = within(dialog).getByLabelText(/estimated hours/i)
    await userEvent.clear(hours); await userEvent.type(hours, '5')
    expect(within(dialog).getByRole('button', { name: /^add task$/i })).toBeDisabled()
    await userEvent.clear(hours); await userEvent.type(hours, '1.5')
    await userEvent.click(within(dialog).getByRole('button', { name: /^add task$/i }))
    await waitFor(() => expect(plansApi.addTask).toHaveBeenCalledWith('7', expect.objectContaining({ title: 'Write the data loader', estimated_hours: 1.5, planned_date: null })))
  })

  it('checks a task off with the hours spent and a note, only after approval', async () => {
    plansApi.get.mockResolvedValue(plan({ status: 'APPROVED', can_check_in: true, can_submit: false, approved_at: '2030-01-07T09:00:00' }))
    plansApi.checkIn.mockResolvedValue(plan({ status: 'APPROVED', can_check_in: true, tasks: [task({ status: 'DONE', actual_hours: 2.5, completed_at: '2030-01-08T10:00:00', completion_note: 'Added an index' })] }))
    show()
    await userEvent.click(await screen.findByRole('button', { name: /check in: train the baseline model/i }))
    const dialog = await screen.findByRole('dialog')
    const hours = within(dialog).getByLabelText(/hours you actually spent/i)
    await userEvent.clear(hours); await userEvent.type(hours, '2.5')
    await userEvent.type(within(dialog).getByLabelText(/note for the employer/i), 'Added an index')
    await userEvent.click(within(dialog).getByRole('button', { name: /mark as done/i }))
    await waitFor(() => expect(plansApi.checkIn).toHaveBeenCalledWith('7', 1, { done: true, hours_spent: 2.5, note: 'Added an index' }))
    expect(await screen.findByText(/2\.5 h spent/i)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /undo check-in/i })).toBeInTheDocument()
  })

  it('offers no check-in box before approval', async () => {
    plansApi.get.mockResolvedValue(plan())
    show()
    await screen.findByText('Train the baseline model')
    expect(screen.queryByRole('button', { name: /check in:/i })).not.toBeInTheDocument()
  })

  it('shows a server refusal as a message and reloads the plan', async () => {
    plansApi.get.mockResolvedValue(plan())
    plansApi.submit.mockRejectedValue({ response: { status: 409, data: { detail: 'The plan is already with the employer.' } } })
    show()
    await userEvent.click(await screen.findByRole('button', { name: /send for approval/i }))
    expect(await screen.findByText(/already with the employer/i)).toBeInTheDocument()
    expect(plansApi.get).toHaveBeenCalledTimes(2)
  })
})

describe('employer view', () => {
  const asEmployer = (over = {}) => plan({ side: 'employer', status: 'SUBMITTED', can_edit: false, can_submit: false, can_review: true, ...over })

  it('approves a submitted plan', async () => {
    plansApi.get.mockResolvedValue(asEmployer())
    plansApi.review.mockResolvedValue(asEmployer({ status: 'APPROVED', can_review: false }))
    show()
    expect(screen.queryByRole('button', { name: /add task/i })).not.toBeInTheDocument()
    await userEvent.click(await screen.findByRole('button', { name: /approve plan/i }))
    await userEvent.click(within(await screen.findByRole('dialog')).getByRole('button', { name: /approve plan/i }))
    await waitFor(() => expect(plansApi.review).toHaveBeenCalledWith('7', 'APPROVE', ''))
    expect(await screen.findByText('Approved')).toBeInTheDocument()
  })

  it('needs a reason to send a plan back', async () => {
    plansApi.get.mockResolvedValue(asEmployer())
    plansApi.review.mockResolvedValue(asEmployer({ status: 'CHANGES_REQUESTED', can_review: false }))
    show()
    await userEvent.click(await screen.findByRole('button', { name: /ask for changes/i }))
    const dialog = await screen.findByRole('dialog')
    const send = within(dialog).getByRole('button', { name: /send back/i })
    expect(send).toBeDisabled()
    await userEvent.type(within(dialog).getByLabelText(/what should change/i), 'Too much on Monday')
    await userEvent.click(send)
    await waitFor(() => expect(plansApi.review).toHaveBeenCalledWith('7', 'REQUEST_CHANGES', 'Too much on Monday'))
  })

  it('shows nothing of a plan that has not been sent', async () => {
    plansApi.get.mockResolvedValue(asEmployer({ visible: false, tasks: [], status: 'DRAFT', can_review: false }))
    show()
    expect(await screen.findByText(/no plan to look at yet/i)).toBeInTheDocument()
  })

  it('flags changes made after approval', async () => {
    plansApi.get.mockResolvedValue(asEmployer({ status: 'DRAFT', can_review: false, modified_since_approval: true }))
    show()
    expect(await screen.findByText(/changed since it was approved/i)).toBeInTheDocument()
  })
})

describe('finishing and discussing', () => {
  it('completes the project after confirming open work, and says the hours are released', async () => {
    const employer = (over = {}) => plan({ side: 'employer', status: 'APPROVED', can_edit: false, can_submit: false, can_review: false, can_complete: true, open_tasks: 1, approved_at: '2030-01-07T09:00:00', health: 'ON_TRACK', ...over })
    plansApi.get.mockResolvedValue(employer())
    plansApi.complete = vi.fn().mockResolvedValue({})
    show()
    await userEvent.click(await screen.findByRole('button', { name: /complete project/i }))
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getByText(/not checked off; they stay in the plan as not done/i)).toBeInTheDocument()
    await userEvent.click(within(dialog).getByRole('button', { name: /complete and release/i }))
    await waitFor(() => expect(plansApi.complete).toHaveBeenCalledWith('7', true))
  })

  it('opens the discussion of a task and sends a message', async () => {
    plansApi.get.mockResolvedValue(plan({ tasks: [task({ comment_count: 1 })] }))
    plansApi.comments = vi.fn().mockResolvedValue([{ id: 1, author_name: 'Priya', mine: false, side: 'employer', body: 'Which dataset?', created_at: '2030-01-08T09:00:00' }])
    plansApi.addComment = vi.fn().mockResolvedValue([])
    show()
    await userEvent.click(await screen.findByRole('button', { name: /discuss train the baseline model/i }))
    expect(await screen.findByText('Which dataset?')).toBeInTheDocument()
    await userEvent.type(screen.getByLabelText(/write a message/i), 'The v3 export')
    await userEvent.click(screen.getByRole('button', { name: /^send$/i }))
    await waitFor(() => expect(plansApi.addComment).toHaveBeenCalledWith('7', 1, 'The v3 export'))
  })
})

describe('plan lifecycle', () => {
  it('shows a completed plan as closed with how the work went, and its history', async () => {
    plansApi.get.mockResolvedValue(plan({ status: 'COMPLETED', allocation_status: 'COMPLETED', approved_at: '2030-01-07T09:00:00', closed_at: '2030-01-20T09:00:00',
      can_edit: false, can_submit: false, tasks: [task({ status: 'DONE' })],
      summary: { tasks_total: 1, tasks_done: 1, unscheduled: 0, overdue: 0, planned_hours: 2, done_hours: 2, spent_hours: 2.5, extra_hours: 0, percent: 100 },
      completion: { ready_to_complete: false, tasks_total: 1, tasks_done: 1, done_on_time: 1, done_late: 0, planned_hours: 2, spent_hours: 2.5, extra_hours: 0, hours_variance_percent: 25 } }))
    plansApi.history.mockResolvedValue([
      { id: 1, event: 'auto_generated', from_status: null, to_status: 'APPROVED', actor_name: 'Dana Dev', actor_role: 'EMPLOYEE', note: 'Drafted on accept: 5 tasks', revision: 1, at: '2030-01-07T09:00:00' },
      { id: 2, event: 'completed', from_status: 'APPROVED', to_status: 'COMPLETED', actor_name: 'Acme Ltd', actor_role: 'EMPLOYER', note: 'Completed by the employer', revision: 1, at: '2030-01-20T09:00:00' },
    ])
    show()
    expect(await screen.findByText(/The plan is closed and kept as a record/i)).toBeInTheDocument()
    expect(screen.getByText(/1 of 1 tasks done \(1 on time, 0 late\)/i)).toBeInTheDocument()
    expect(await screen.findByText('Plan drafted automatically')).toBeInTheDocument()
    expect(screen.getByText('Project completed')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /add task/i })).not.toBeInTheDocument()
  })
})
