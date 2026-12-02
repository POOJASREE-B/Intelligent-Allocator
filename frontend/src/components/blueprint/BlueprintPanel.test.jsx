import React from 'react'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, it, expect, vi } from 'vitest'
import BlueprintPanel from './BlueprintPanel'

const blueprint = {
  archetype: 'Web application',
  features: [{ title: 'Sign in', priority: 'MUST', hours: 10, risky: false, depends_on: [], included: true, note: '' }, { title: 'Dark mode', priority: 'COULD', hours: 8, risky: false, depends_on: [], included: false, note: 'Left for next time' }],
  total_hours: 120, recommended_hours_per_week: 15, recommended_weeks: 8, fits_window: true, notes: ['3 features found'], basis: 'Estimate by rule, not measurement.',
  phases: [{ key: 'structure', name: '1. Project structure', goal: 'A repository.', hours: 10, steps: [
    { id: 'repo', title: 'Create the repository', description: 'Do it.', done_when: 'It exists.', hours: 2, priority: 'ESSENTIAL', sources: [{ title: 'Git docs', url: 'https://git-scm.com/doc', why: 'basics' }] }] }],
}

describe('BlueprintPanel', () => {
  it('shows the recommended hours and offers to use them only when they differ', async () => {
    const use = vi.fn()
    render(<BlueprintPanel blueprint={blueprint} currentHoursPerWeek={20} onUseRecommended={use} />)
    await userEvent.click(screen.getByRole('button', { name: /use 15 h/i }))
    expect(use).toHaveBeenCalledWith(15)
  })
  it('hides the button when the hours already match and opens a phase to show steps and links', async () => {
    render(<BlueprintPanel blueprint={blueprint} currentHoursPerWeek={15} onUseRecommended={() => {}} />)
    expect(screen.queryByRole('button', { name: /use 15 h/i })).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: /project structure/i }))
    expect(screen.getByText(/done when: it exists/i)).toBeTruthy()
    expect(screen.getByRole('link', { name: /git docs/i }).getAttribute('href')).toBe('https://git-scm.com/doc')
  })
  it('renders nothing without a blueprint and warns when the dates are too short', () => {
    const { container, rerender } = render(<BlueprintPanel blueprint={null} />)
    expect(container.firstChild).toBeNull()
    rerender(<BlueprintPanel blueprint={{ ...blueprint, fits_window: false }} />)
    expect(screen.getByRole('alert').textContent).toMatch(/too short/i)
  })
  it('lists features in order with their priority and what was left out', () => {
    render(<BlueprintPanel blueprint={blueprint} currentHoursPerWeek={15} onUseRecommended={() => {}} />)
    expect(screen.getByText('Sign in')).toBeTruthy()
    expect(screen.getByText(/left for next time/i)).toBeTruthy()
    expect(screen.getByText('Must')).toBeTruthy()
  })
})
