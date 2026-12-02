import React from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import NotificationBell from './NotificationBell'

vi.mock('../../api/notifications', () => ({ notificationsApi: { list: vi.fn(), read: vi.fn(), readAll: vi.fn() } }))
import { notificationsApi } from '../../api/notifications'

const item = (over = {}) => ({ id: 1, kind: 'plan.submitted', title: 'Dana sent a plan for approval', body: 'Churn model', link: '/plans/7', created_at: '2030-01-08T09:00:00', read: false, ...over })
const show = () => render(<MemoryRouter><Routes><Route path="/" element={<NotificationBell />} /><Route path="/plans/:id" element={<p>plan page</p>} /></Routes></MemoryRouter>)

beforeEach(() => vi.clearAllMocks())

describe('notification bell', () => {
  it('shows the unread count and opens what a notification is about', async () => {
    notificationsApi.list.mockResolvedValue({ unread: 1, items: [item()] })
    notificationsApi.read.mockResolvedValue(item({ read: true }))
    show()
    await userEvent.click(await screen.findByRole('button', { name: /1 unread/i }))
    await userEvent.click(await screen.findByText('Dana sent a plan for approval'))
    expect(notificationsApi.read).toHaveBeenCalledWith(1)
    expect(await screen.findByText('plan page')).toBeInTheDocument()
  })
  it('marks everything read', async () => {
    notificationsApi.list.mockResolvedValue({ unread: 2, items: [item(), item({ id: 2 })] })
    notificationsApi.readAll.mockResolvedValue({ unread: 0, items: [item({ read: true }), item({ id: 2, read: true })] })
    show()
    await userEvent.click(await screen.findByRole('button', { name: /2 unread/i }))
    await userEvent.click(screen.getByRole('button', { name: /mark all read/i }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Notifications' })).toBeInTheDocument())
  })
  it('says so when there is nothing', async () => {
    notificationsApi.list.mockResolvedValue({ unread: 0, items: [] })
    show()
    await userEvent.click(await screen.findByRole('button', { name: 'Notifications' }))
    expect(await screen.findByText(/nothing yet/i)).toBeInTheDocument()
  })
})
